package com.willfp.libreforge.integrations.mythicmobs

import com.willfp.libreforge.triggers.DispatchedTrigger
import io.lumine.mythic.api.skills.damage.SkillHitV1
import io.lumine.mythic.bukkit.events.MythicDamageEvent
import org.bukkit.event.entity.EntityDamageByEntityEvent
import org.bukkit.plugin.Plugin
import java.lang.invoke.MethodHandles
import java.lang.invoke.MethodType
import java.util.UUID

internal object HitBridge {
    @Volatile var active = false
        private set

    fun connect(plugin: Plugin) {
        if (active) return
        // Both experimental APIs register as version 1. Check every call site before
        // allowing MM to hand off damage processing, including the return types.
        val reason = try {
            checkContract(SkillHitV1::class.java, MythicDamageEvent::class.java)
            if (SkillHitV1.register(plugin, 1)) {
                active = true
                plugin.logger.info("SkillHit v1 active")
                return
            }
            "registration declined"
        } catch (e: LinkageError) {
            e.toString()
        } catch (e: Exception) {
            e.toString()
        }
        plugin.logger.info("SkillHit v1 unavailable ($reason), legacy damage handling")
    }

    internal fun checkContract(api: Class<*>, mythicEvent: Class<*>) {
        val lookup = MethodHandles.publicLookup()
        fun check(name: String, result: Class<*>, vararg args: Class<*>) {
            lookup.findStatic(api, name, MethodType.methodType(result, args.toList()))
        }
        check("register", Boolean::class.javaPrimitiveType!!, Plugin::class.java, Int::class.javaPrimitiveType!!)
        check("unregister", Void.TYPE, Plugin::class.java)
        check("attempt", Void.TYPE, mythicEvent, UUID::class.java, Any::class.java)
        check("consume", Boolean::class.javaPrimitiveType!!, EntityDamageByEntityEvent::class.java, UUID::class.java, Any::class.java)
    }

    fun replayed(trigger: DispatchedTrigger, uuid: UUID): Boolean {
        val data = trigger.data
        when (val event = data.event) {
            is MythicDamageEvent -> SkillHitV1.attempt(event, uuid, data.holder)
            is EntityDamageByEntityEvent -> return SkillHitV1.consume(event, uuid, data.holder)
        }
        return false
    }

    fun disconnect(plugin: Plugin) {
        if (!active) return
        active = false
        SkillHitV1.unregister(plugin)
    }
}
