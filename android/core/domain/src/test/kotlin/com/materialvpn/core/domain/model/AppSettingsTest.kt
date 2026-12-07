package com.materialvpn.core.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppSettingsTest {
    @Test
    fun defaultsMatchContract() {
        val settings = AppSettings()
        assertEquals(1400, settings.mtu)
        assertEquals(TunStack.SYSTEM, settings.tunStack)
        assertEquals(ThemeColor.DYNAMIC, settings.themeColor)
        assertTrue(SettingsValidator.validate(settings))
    }

    @Test
    fun mtuBoundariesAreInclusive() {
        assertTrue(SettingsValidator.validate(AppSettings(mtu = SettingsValidator.MIN_MTU)))
        assertTrue(SettingsValidator.validate(AppSettings(mtu = SettingsValidator.MAX_MTU)))
    }

    @Test
    fun mtuOutsideBoundariesIsInvalid() {
        for (mtu in listOf(Int.MIN_VALUE, 0, 127, 10_001, Int.MAX_VALUE)) {
            assertFalse("MTU $mtu should be invalid", SettingsValidator.validate(AppSettings(mtu = mtu)))
        }
    }
}
