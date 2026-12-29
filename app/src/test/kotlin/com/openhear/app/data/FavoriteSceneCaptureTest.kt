package com.openhear.app.data

import com.openhear.protocol.Eq
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FavoriteSceneCaptureTest {

    @Test
    fun withCapturedSoundReplacesAcousticSettingsWhilePreservingMetadataAndTriggers() {
        val existing = FavoriteScene(
            id = "home-id",
            name = "Home",
            iconKey = "home",
            colorIndex = 2,
            pinned = true,
            program = 0,
            programLabel = "All-Around",
            leftVolumeRaw = 170,
            rightVolumeRaw = 170,
            presetName = "NOISE_FILTER",
            eqBass = -5,
            eqMiddle = -5,
            eqTreble = -5,
            crossoverLow = 2,
            crossoverHigh = 5,
            eqBands = List(10) { 1 },
            enhancerPositions = listOf("NOISE_STRONG", "WIND_STRONG"),
            autoApply = true,
            geofenceLat = 29.7604,
            geofenceLng = -95.3698,
            geofenceRadiusM = 200,
            locationLabel = "House",
            wifiSsids = listOf("HomeWiFi"),
            scheduleEnabled = true,
            scheduleStartMin = 480,
            scheduleEndMin = 1320,
            scheduleDaysMask = 0b1111111,
        )
        val live = FavoriteScene(
            name = "",
            program = 1,
            programLabel = "Hear in Noise",
            leftVolumeRaw = 190,
            rightVolumeRaw = 185,
            presetName = null, // switched from preset to custom EQ
            eqBass = 2,
            eqMiddle = 1,
            eqTreble = -1,
            crossoverLow = null,
            crossoverHigh = null,
            eqBands = null,
            enhancerPositions = listOf("NOISE_MILD"),
        )

        val updated = existing.withCapturedSound(live)

        // Preserves identity, visuals, and automation triggers
        assertEquals("home-id", updated.id)
        assertEquals("Home", updated.name)
        assertEquals("home", updated.iconKey)
        assertEquals(2, updated.colorIndex)
        assertTrue(updated.pinned)
        assertTrue(updated.autoApply)
        assertEquals(29.7604, updated.geofenceLat!!, 0.0001)
        assertEquals(listOf("HomeWiFi"), updated.wifiSsids)
        assertTrue(updated.scheduleEnabled)

        // Updates sound settings and clears old preset / Pro bands when live uses custom EQ
        assertEquals(1, updated.program)
        assertEquals("Hear in Noise", updated.programLabel)
        assertEquals(190, updated.leftVolumeRaw)
        assertEquals(185, updated.rightVolumeRaw)
        assertNull(updated.presetName)
        assertEquals(Eq(2, 1, -1), updated.eqOrNull())
        assertFalse(updated.hasProGain())
        assertEquals(listOf("NOISE_MILD"), updated.enhancerPositions)
    }

    @Test
    fun withCapturedSoundKeepsDisconnectedEarVolumeAndUnloadedSound() {
        val existing = FavoriteScene(
            id = "office-id",
            name = "Office",
            program = 0,
            programLabel = "All-Around",
            leftVolumeRaw = 160,
            rightVolumeRaw = 165,
            eqBass = 0,
            eqMiddle = 2,
            eqTreble = 3,
            enhancerPositions = listOf("IMPULSE_STRONG"),
        )
        // Only Right ear connected and SoundUiState not yet loaded
        val partialLive = FavoriteScene(
            name = "",
            program = 0,
            programLabel = "All-Around",
            leftVolumeRaw = null,
            rightVolumeRaw = 180,
        )

        val updated = existing.withCapturedSound(partialLive)
        assertEquals(160, updated.leftVolumeRaw)
        assertEquals(180, updated.rightVolumeRaw)
        assertEquals(Eq(0, 2, 3), updated.eqOrNull())
        assertEquals(listOf("IMPULSE_STRONG"), updated.enhancerPositions)
    }

    @Test
    fun hasSameSoundAsIgnoresMetadataAndEnhancerOrder() {
        val a = FavoriteScene(
            id = "1",
            name = "Home",
            program = 0,
            leftVolumeRaw = 170,
            rightVolumeRaw = 170,
            eqBass = 1,
            eqMiddle = 0,
            eqTreble = -2,
            enhancerPositions = listOf("NOISE_MILD", "WIND_STRONG"),
        )
        val b = a.copy(
            id = "2",
            name = "Renamed",
            enhancerPositions = listOf("WIND_STRONG", "NOISE_MILD"),
        )
        assertTrue(a.hasSameSoundAs(b))
        assertFalse(a.hasSameSoundAs(b.copy(eqBass = 2)))
        assertFalse(a.hasSameSoundAs(b.copy(streamVolumeRaw = 180)))
    }
}
