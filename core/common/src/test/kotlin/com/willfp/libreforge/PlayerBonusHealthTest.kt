package com.willfp.libreforge

import org.bukkit.NamespacedKey
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class PlayerBonusHealthTest {
    private val first = NamespacedKey("eco", "880189724_1")

    @Test fun `recognizes the generated key and later counters`() {
        for (n in listOf(1, 2, 65, 110, Int.MAX_VALUE)) {
            assertEquals(n, bonusHealthIndex(NamespacedKey("eco", "880189724_$n"), first))
        }
    }

    @Test fun `preserves same short name under other owners and other effects`() {
        assertNull(bonusHealthIndex(NamespacedKey("other", first.key), first))
        for (key in listOf("8801897240_1", "88018972_1", "other_1", "880189724", "880189724_1_extra")) {
            assertNull(bonusHealthIndex(NamespacedKey("eco", key), first))
        }
    }

    @Test fun `rejects noncanonical zero negative and overflowing counters`() {
        for (n in listOf("", "0", "01", "-1", "1.2", "2147483648", "1_2")) {
            assertNull(bonusHealthIndex(NamespacedKey("eco", "880189724_$n"), first))
        }
    }
}
