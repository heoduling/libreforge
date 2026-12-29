package com.willfp.libreforge

import com.willfp.libreforge.effects.impl.EffectBonusHealth
import com.willfp.libreforge.effects.templates.AttributeEffect
import org.bukkit.attribute.Attribute
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Player
import java.util.logging.Level

// Scope is synchronous. Only the collected work crosses the scheduler boundary.
internal class BonusHealthReplacement private constructor(
    private val player: Player,
    private val parent: BonusHealthReplacement?,
    private val retained: List<ProvidedEffectBlock>?
) {
    private val operations = ArrayList<Runnable>(2)

    fun finish() {
        if (parent == null) active.remove() else active.set(parent)
        if (operations.isEmpty()) return
        val target = player
        val work = operations
        SchedulerHelper.runTask(plugin, target, Runnable {
            if (!target.isValid || !target.isOnline || target.isDead) return@Runnable
            try {
                for (mutation in work) {
                    try {
                        mutation.run()
                    } catch (e: Exception) {
                        plugin.logger.log(Level.SEVERE, "Could not apply a bonus_health change", e)
                    }
                }
                // Removing an effect pops the last key, even if another source was removed.
                // Keep the lower keys aligned with the surviving effects before limiting health.
                if (retained != null) PlayerBonusHealth.reconcileExisting(target, retained)
            } finally {
                if (target.isValid && target.isOnline && !target.isDead) {
                    target.getAttribute(Attribute.MAX_HEALTH)?.let {
                        EffectBonusHealth.constrainAttribute(target, it.value)
                    }
                }
            }
        })
    }

    companion object {
        private val active = ThreadLocal<BonusHealthReplacement>()

        private fun hasHealth(blocks: List<ProvidedEffectBlock>) =
            blocks.any { block -> block.effect.effects.any { it.effect.id == "bonus_health" && it.effect === EffectBonusHealth } }

        fun begin(
            dispatcher: Dispatcher<*>,
            removed: List<ProvidedEffectBlock>,
            added: List<ProvidedEffectBlock>,
            retained: List<ProvidedEffectBlock>
        ): BonusHealthReplacement? {
            if (removed.isEmpty() || dispatcher !is EntityDispatcher) return null
            val target = dispatcher.dispatcher as? Player ?: return null
            if (!hasHealth(removed)) return null
            val survivors = retained.takeIf { hasHealth(it) }
            if (survivors == null && !hasHealth(added)) return null
            return BonusHealthReplacement(target, active.get(), survivors).also { active.set(it) }
        }

        fun collect(effect: AttributeEffect, entity: LivingEntity, mutation: Runnable): Boolean {
            if (effect !== EffectBonusHealth) return false
            val batch = active.get()
            if (batch == null) {
                active.remove()
                return false
            }
            if (batch.player !== entity) return false
            batch.operations.add(mutation)
            return true
        }
    }
}
