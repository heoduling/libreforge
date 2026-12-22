package com.willfp.libreforge.effects.templates

import com.willfp.eco.core.config.interfaces.Config
import com.willfp.libreforge.BonusHealthReplacement
import com.willfp.libreforge.Dispatcher
import com.willfp.libreforge.NoCompileData
import com.willfp.libreforge.PlayerBonusHealth
import com.willfp.libreforge.ProvidedHolder
import com.willfp.libreforge.SchedulerHelper
import com.willfp.libreforge.effects.Effect
import com.willfp.libreforge.effects.Identifiers
import com.willfp.libreforge.effects.impl.EffectBonusHealth
import com.willfp.libreforge.get
import com.willfp.libreforge.plugin
import org.bukkit.attribute.Attribute
import org.bukkit.attribute.AttributeInstance
import org.bukkit.attribute.AttributeModifier
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Player
import org.bukkit.inventory.EquipmentSlotGroup

abstract class AttributeEffect(
    id: String,
    private val attribute: Attribute,
    private val operation: AttributeModifier.Operation
) : Effect<NoCompileData>(id) {
    protected abstract fun getValue(config: Config, entity: LivingEntity): Double

    protected open fun canApplyTo(entity: LivingEntity): Boolean = true

    private fun AttributeInstance.clean(name: String, identifiers: Identifiers) {
        for (modifier in this.modifiers.toList()) {
            if (modifier.name == id || modifier.name == name || modifier.name == identifiers.key.key) {
                this.removeModifier(modifier)
            }
        }
    }

    open fun constrainAttribute(entity: LivingEntity, value: Double) {
        // Override this to constrain the attribute value, e.g. to set health below max health.
    }

    override fun onEnable(
        dispatcher: Dispatcher<*>,
        config: Config,
        identifiers: Identifiers,
        holder: ProvidedHolder,
        compileData: NoCompileData
    ) {
        val entity = dispatcher.get<LivingEntity>() ?: return

        if (!canApplyTo(entity)) {
            return
        }

        val mutation = Runnable {
            val instance = entity.getAttribute(attribute) ?: return@Runnable
            val modifierName = "libreforge:${this.id} - ${identifiers.key.key} (${holder.holder.id})"

            val health = entity is Player && id == "bonus_health" && this === EffectBonusHealth
            if (health) {
                if (!PlayerBonusHealth.canReplace(instance, identifiers.key)) return@Runnable
            } else {
                instance.clean(modifierName, identifiers)
            }

            val modifier = attributeModifier(
                identifiers,
                modifierName,
                getValue(config, entity),
                operation
            )

            instance.removeModifier(modifier)
            instance.addModifier(modifier)
        }
        if (id == "bonus_health" && BonusHealthReplacement.collect(this, entity, mutation)) return
        SchedulerHelper.runTask(plugin, entity, mutation)
    }

    override fun onDisable(dispatcher: Dispatcher<*>, identifiers: Identifiers, holder: ProvidedHolder) {
        val entity = dispatcher.get<LivingEntity>() ?: return

        if (!canApplyTo(entity)) {
            return
        }

        val modifierName = "libreforge:${this.id} - ${identifiers.key.key} (${holder.holder.id})"

        val mutation = Runnable {
            val instance = entity.getAttribute(attribute) ?: return@Runnable

            if (entity is Player && id == "bonus_health" && this === EffectBonusHealth) {
                if (!PlayerBonusHealth.canReplace(instance, identifiers.key)) return@Runnable
            } else {
                instance.clean(modifierName, identifiers)
            }

            instance.removeModifier(
                attributeModifier(
                    identifiers,
                    modifierName,
                    0.0,
                    operation
                )
            )
        }
        if (id == "bonus_health" && BonusHealthReplacement.collect(this, entity, mutation)) return
        SchedulerHelper.runTask(plugin, entity, mutation)

        // Run on next tick to prevent constraining to the lower value during reloads.
        SchedulerHelper.runTaskLater(plugin, entity, Runnable {
            if (!entity.isValid) return@Runnable
            val currentInstance = entity.getAttribute(attribute) ?: return@Runnable
            constrainAttribute(entity, currentInstance.value)
        }, 1)
    }

    private fun attributeModifier(
        identifiers: Identifiers,
        name: String,
        value: Double,
        operation: AttributeModifier.Operation
    ) = AttributeModifier(
        identifiers.key,
        value,
        operation,
        EquipmentSlotGroup.ANY
    )
}
