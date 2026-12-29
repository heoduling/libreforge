package com.willfp.libreforge.triggers.impl

import com.willfp.eco.core.drops.DropQueue
import com.willfp.eco.core.integrations.antigrief.AntigriefManager
import com.willfp.eco.util.isPlayerPlaced
import com.willfp.libreforge.filterNotEmpty
import com.willfp.libreforge.SchedulerHelper
import com.willfp.libreforge.toDispatcher
import com.willfp.libreforge.plugin
import com.willfp.libreforge.triggers.PlayerPlacedSnapshot
import com.willfp.libreforge.triggers.Trigger
import com.willfp.libreforge.triggers.TriggerData
import com.willfp.libreforge.triggers.TriggerParameter
import com.willfp.libreforge.triggers.event.DropCause
import com.willfp.libreforge.triggers.event.DropContext
import com.willfp.libreforge.triggers.event.EditableDropEvent
import org.bukkit.GameMode
import org.bukkit.Material
import org.bukkit.block.Block
import org.bukkit.block.Container
import org.bukkit.block.data.BlockData
import org.bukkit.entity.Item
import org.bukkit.inventory.ItemStack
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.block.BlockDropItemEvent
import org.bukkit.event.block.BlockBreakEvent
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

object TriggerBlockItemDrop : Trigger("block_item_drop") {
    private data class BreakKey(val world: UUID, val x: Int, val y: Int, val z: Int, val player: UUID)
    private class SourceSnapshot(val placed: Boolean, val material: Material)
    private val pendingSources = ConcurrentHashMap<BreakKey, SourceSnapshot>()

    private fun key(block: Block, player: UUID) = BreakKey(
        block.world.uid, block.x, block.y, block.z, player
    )

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    fun captureSource(event: BlockBreakEvent) {
        val block = event.block
        val key = key(block, event.player.uniqueId)
        val snapshot = SourceSnapshot(block.isPlayerPlaced, block.type)
        pendingSources[key] = snapshot
        // Expire on this block's region: a global tick can run before its drop event finishes.
        // Breaks without drops and cancelled breaks must not leave a snapshot for a later break.
        SchedulerHelper.runTaskLater(plugin, block.location, {
            pendingSources.remove(key, snapshot)
        }, 1)
    }

    override val description = "Fires when a block broken by the player drops its items."

    override val categories = setOf("world")

    override val parameterDescriptions = mapOf(
        TriggerParameter.BLOCK to "The block that was broken.",
        TriggerParameter.LOCATION to "The location of the broken block.",
        TriggerParameter.ITEM to "Empty — the drops are exposed through the drop count, not a single item.",
        TriggerParameter.VALUE to "The total number of items dropped."
    )

    override val parameters = setOf(
        TriggerParameter.PLAYER,
        TriggerParameter.BLOCK,
        TriggerParameter.EVENT,
        TriggerParameter.LOCATION,
        TriggerParameter.ITEM,
        TriggerParameter.VALUE
    )

    @EventHandler(
        ignoreCancelled = true,
        priority = EventPriority.LOW
    )
    fun handle(event: BlockDropItemEvent) {
        val player = event.player
        val block = event.block
        val source = pendingSources.remove(key(block, player.uniqueId))

        if (player.gameMode == GameMode.CREATIVE || player.gameMode == GameMode.SPECTATOR) {
            return
        }

        if (event.blockState is Container) {
            return
        }

        if (!AntigriefManager.canBreakBlock(player, block)) {
            return
        }

        // Missing snapshots are treated as ineligible, rather than rewarding a potentially
        // player-placed block based on an entry mcMMO has already deleted.
        val wasPlayerPlaced = source?.takeIf { it.material == event.blockState.type }?.placed ?: true
        val brokenBlock = BrokenBlock(block, event.blockState.type, event.blockState.blockData, wasPlayerPlaced)

        val itemEntityToStack = event.items.associateWith { it.itemStack }
        val originalDrops = itemEntityToStack.values.toList().filterNotEmpty()

        val editableEvent = EditableDropEvent(
            initialDrops = originalDrops,
            cause = DropCause.BLOCK,
            context = DropContext(
                player = player,
                block = brokenBlock,
                blockState = event.blockState,
                tool = player.inventory.itemInMainHand
            ),
            dropLocation = block.location,
            cancellable = event
        )

        this.dispatch(
            player.toDispatcher(),
            TriggerData(
                player = player,
                block = brokenBlock,
                location = block.location,
                event = editableEvent,
                item = null,
                value = originalDrops.sumOf { it.amount }.toDouble()
            )
        )

        val dropResults = editableEvent.items

        val remainingDrops = editableEvent.drops
        event.items.removeIf { item ->
            val stack = itemEntityToStack[item] ?: return@removeIf true
            remainingDrops.none { drop -> drop === stack }
        }

        for (item in event.items) {
            val stack = itemEntityToStack[item] ?: continue
            item.setItemStack(stack)
        }

        // Reading editableEvent.items twice would reapply smelting and fortune.
        val added = remainingDrops.filter { stack -> itemEntityToStack.values.none { it === stack } }
        if (added.isEmpty() && dropResults.none { it.xp > 0 }) return

        val sources = event.items.map { item ->
            val stack = itemEntityToStack.getValue(item)
            RewardSource(item, stack.type, dropResults.firstOrNull { it.item === stack }?.xp ?: 0)
        }
        val addedXp = dropResults.sumOf { result -> if (added.any { it === result.item }) result.xp else 0 }
        pendingRewards[event] = Rewards(sources, added, addedXp)
    }

    private class RewardSource(val entity: Item, val type: Material, val xp: Int) {
        var handedOff = false
        fun present(event: BlockDropItemEvent): Boolean =
            event.items.any { it === entity } && entity.itemStack.type == type
    }
    private class Rewards(val sources: List<RewardSource>, val added: List<ItemStack>, val addedXp: Int)

    // A break position or player id can be reused within a tick. Match only
    // this synchronous drop event, and never retain an entry during delivery.
    private val pendingRewards = ConcurrentHashMap<BlockDropItemEvent, Rewards>()

    // All HIGH collectors have run, but their MONITOR callbacks have not yet
    // consumed the reservations. An empty list alone proves nothing.
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun checkPickup(event: BlockDropItemEvent) {
        val sources = pendingRewards[event]?.sources ?: return
        if (sources.all { source -> source.handedOff || event.items.any { it === source.entity } }) return

        FxBlockClaims.read(event, sources.singleOrNull()?.entity) { entity, type ->
            sources.firstOrNull { it.entity === entity && it.type == type }?.handedOff = true
        }
    }

    internal fun beforeQueue(event: BlockDropItemEvent) {
        val rewards = pendingRewards[event] ?: return
        for (source in rewards.sources) {
            if (source.present(event)) source.handedOff = true
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun finishRewards(event: BlockDropItemEvent) {
        val rewards = pendingRewards.remove(event) ?: return
        if (event.isCancelled) return

        var xp = rewards.addedXp
        var accepted = rewards.sources.isEmpty()
        for (source in rewards.sources) {
            if (source.handedOff || source.present(event)) {
                accepted = true
                xp += source.xp
            }
        }
        if (!accepted) return

        // Keep the separate eco queue pushes and mending/XP listeners intact.
        if (rewards.added.isNotEmpty()) {
            DropQueue(event.player).setLocation(event.block.location).addItems(rewards.added).push()
        }
        if (xp > 0) {
            DropQueue(event.player).setLocation(event.block.location).addXP(xp).push()
        }
    }

    private class BrokenBlock(
        private val block: Block,
        private val type: Material,
        private val data: BlockData,
        override val wasPlayerPlaced: Boolean
    ): Block by block, PlayerPlacedSnapshot {
        override fun getType() = type
        override fun getBlockData(): BlockData = data
    }
}
