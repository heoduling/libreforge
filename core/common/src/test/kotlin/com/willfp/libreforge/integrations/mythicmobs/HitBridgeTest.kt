package com.willfp.libreforge.integrations.mythicmobs

import org.bukkit.event.entity.EntityDamageByEntityEvent
import org.bukkit.plugin.Plugin
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.util.UUID

@Suppress("UNUSED_PARAMETER")
class HitBridgeTest {
    open class Registration {
        companion object {
            // A contract check must never register a partner.
            @JvmStatic fun register(plugin: Plugin, version: Int): Boolean = error("registered during validation")
            @JvmStatic fun unregister(plugin: Plugin) = Unit
        }
    }

    open class Attempts : Registration() {
        companion object {
            @JvmStatic fun attempt(event: Any, effect: UUID, source: Any) = Unit
        }
    }

    class Complete : Attempts() {
        companion object {
            @JvmStatic fun consume(event: EntityDamageByEntityEvent, effect: UUID, source: Any) = false
        }
    }

    class WrongReturn : Attempts() {
        companion object {
            @JvmStatic fun consume(event: EntityDamageByEntityEvent, effect: UUID, source: Any) = Unit
        }
    }

    @Test fun completeContractDoesNotRegister() {
        HitBridge.checkContract(Complete::class.java, Any::class.java)
    }

    @Test fun registrationAloneIsNotEnough() {
        assertThrows(NoSuchMethodException::class.java) {
            HitBridge.checkContract(Registration::class.java, Any::class.java)
        }
    }

    @Test fun rejectsIncorrectReturnType() {
        assertThrows(NoSuchMethodException::class.java) {
            HitBridge.checkContract(WrongReturn::class.java, Any::class.java)
        }
    }

    @Test fun rejectsIncorrectEventClass() {
        assertThrows(NoSuchMethodException::class.java) {
            HitBridge.checkContract(Complete::class.java, String::class.java)
        }
    }
}
