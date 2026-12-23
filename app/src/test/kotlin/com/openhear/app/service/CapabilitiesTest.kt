package com.openhear.app.service

import com.openhear.protocol.Eq
import com.openhear.protocol.Side
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CapabilitiesTest {

    @Test
    fun hidesUnsupportedFeaturesOnConnectedV5NonTinnitusNonBassAid() {
        val left = "AA:BB:CC:DD:EE:01"
        val ui = mapOf(
            left to AidUiState(
                program = 0,
                tap = 0x0000,
                tinnitusPrograms = emptySet(),
                receiver = null,
                hasBass = false,
                sound = SoundUiState(program = 0, eq = Eq.FLAT, presets = emptyList(), tinnitus = null),
            ),
        )
        val info = mapOf(
            left to AidDeviceInfo(
                supportsSound = true,
                supportsStream = true,
                supportsChirp = true,
                supportsPushButton = true,
                supportsReceiverCheck = false,
            ),
        )
        val caps = AidCapabilities.resolve(
            uiMap = ui,
            infoMap = info,
            sidesMap = mapOf(left to Side.LEFT),
            savedSideOf = { null },
            demoMode = false,
        )

        assertTrue(caps.hasConnectedAid)
        assertFalse(caps.hasDualAids)
        assertEquals(setOf(Side.LEFT), caps.availableSides)
        assertTrue(caps.supportsSound)
        assertFalse(caps.supportsTinnitus)
        assertFalse(caps.supportsAuracast)
        assertTrue(caps.supportsPushButton)
        assertTrue(caps.supportsChirp)
        assertFalse(caps.supportsTapControls)
        assertFalse(caps.supportsReceiverCheck)
    }

    @Test
    fun keepsAuracastVisibleWhileBassProbePendingOrSupported() {
        val left = "AA:BB:CC:DD:EE:01"
        val right = "AA:BB:CC:DD:EE:02"
        val uiPending = mapOf(
            left to AidUiState(hasBass = null),
            right to AidUiState(hasBass = null),
        )
        val capsPending = AidCapabilities.resolve(
            uiMap = uiPending,
            infoMap = emptyMap(),
            sidesMap = mapOf(left to Side.LEFT, right to Side.RIGHT),
            savedSideOf = { null },
            demoMode = false,
        )
        assertTrue(capsPending.hasDualAids)
        assertTrue(capsPending.supportsAuracast)

        val uiEnabled = mapOf(
            left to AidUiState(hasBass = true, tap = 0x0101),
            right to AidUiState(hasBass = false),
        )
        val capsEnabled = AidCapabilities.resolve(
            uiMap = uiEnabled,
            infoMap = emptyMap(),
            sidesMap = mapOf(left to Side.LEFT, right to Side.RIGHT),
            savedSideOf = { null },
            demoMode = false,
        )
        assertTrue(capsEnabled.supportsAuracast)
        assertTrue(capsEnabled.supportsTapControls)
    }

    @Test
    fun legacyV1AidHidesSoundChirpAndPushButton() {
        val left = "AA:BB:CC:DD:EE:01"
        val ui = mapOf(left to AidUiState(hasBass = false))
        val info = mapOf(
            left to AidDeviceInfo(
                supportsSound = false,
                supportsStream = false,
                supportsChirp = false,
                supportsPushButton = false,
                supportsReceiverCheck = false,
            ),
        )
        val caps = AidCapabilities.resolve(
            uiMap = ui,
            infoMap = info,
            sidesMap = mapOf(left to Side.LEFT),
            savedSideOf = { null },
            demoMode = false,
        )

        assertFalse(caps.supportsSound)
        assertFalse(caps.supportsChirp)
        assertFalse(caps.supportsPushButton)
        assertFalse(caps.supportsAuracast)
    }
}
