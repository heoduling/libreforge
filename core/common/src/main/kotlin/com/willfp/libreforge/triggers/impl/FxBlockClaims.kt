package com.willfp.libreforge.triggers.impl

import com.willfp.libreforge.plugin
import org.bukkit.Material
import org.bukkit.entity.Item
import org.bukkit.event.EventPriority
import org.bukkit.event.block.BlockDropItemEvent
import org.bukkit.inventory.ItemStack
import org.bukkit.util.Vector
import java.lang.reflect.Field
import java.util.concurrent.atomic.AtomicBoolean

/** Read-only adapter for FX versions without a public block-drop receipt API. */
internal object FxBlockClaims {
    private const val COLLECTOR = "com.dirges.FXEnchant.TelekinesisSupport"
    private val warned = AtomicBoolean()

    // Associate only field descriptors with this particular listener class.
    // Do not retain the plugin, its class loader, events or its pending map.
    private val layouts = object : ClassValue<Array<Field>?>() {
        override fun computeValue(type: Class<*>): Array<Field>? = optional {
            fun nested(name: String) = Class.forName(type.name + "$" + name, false, type.classLoader)
            val batch = nested("PendingRewards")
            val reward = nested("Reward")
            val source = reward.declaredFields.firstOrNull { it.name == "original" }
                ?: reward.getDeclaredField("velocity")
            arrayOf(
                type.getDeclaredField("pending"), batch.getDeclaredField("drops"),
                reward.getDeclaredField("stack"), reward.getDeclaredField("pickup"), source
            ).also { fields ->
                require(Map::class.java.isAssignableFrom(fields[0].type))
                require(List::class.java.isAssignableFrom(fields[1].type))
                require(fields[2].type == ItemStack::class.java && fields[3].type == Boolean::class.javaPrimitiveType)
                require(source.type == if (source.name == "original") Item::class.java else Vector::class.java)
                for (field in fields) require(field.trySetAccessible())
            }
        }
    }

    fun read(event: BlockDropItemEvent, single: Item?, accept: (Item, Material) -> Unit) {
        val handler = event.handlers.registeredListeners.firstOrNull {
            it.priority == EventPriority.HIGH && it.listener.javaClass.name == COLLECTOR &&
                it.plugin.name == "FXEnchant" && it.plugin.isEnabled
        } ?: return
        val (pending, drops, stack, pickup, source) = layouts.get(handler.listener.javaClass) ?: return
        optional {
            val batch = (pending.get(handler.listener) as Map<*, *>)[event] ?: return@optional
            val reserved = drops.get(batch) as List<*>
            for (entry in reserved) {
                if (!pickup.getBoolean(entry)) continue
                val type = (stack.get(entry) as ItemStack).type
                val original = source.get(entry)
                if (original is Item) {
                    accept(original, type)
                } else if (original is Vector && single != null && reserved.size == 1 &&
                    single.isDead && single.itemStack.type == type) {
                    // rc10 saves velocity only for native drops and removes the
                    // entity at HIGH. Never infer identity for ambiguous batches.
                    accept(single, type)
                }
            }
        }
    }

    private inline fun <T> optional(block: () -> T): T? = try {
        block()
    } catch (failure: Throwable) {
        if (failure !is ReflectiveOperationException && failure !is RuntimeException && failure !is LinkageError) {
            throw failure
        }
        if (warned.compareAndSet(false, true)) {
            plugin.logger.warning("Cannot verify FXEnchant block pickups (${failure.javaClass.simpleName}). " +
                "Unconfirmed pickups will not grant extra block rewards.")
        }
        null
    }
}
