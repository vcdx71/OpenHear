package com.openhear.app.data

import com.openhear.protocol.ButtonGesture
import com.openhear.protocol.MappedAction
import com.openhear.protocol.Side
import com.openhear.protocol.SoundEnhancer
import com.openhear.protocol.SoundPresets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsBackupTest {

    @Test
    fun roundTripPreservesSettingsScenesAndButtonsWithSecrets() {
        val scene = FavoriteScene(
            id = "sc-home",
            name = "Home",
            iconKey = "home",
            colorIndex = 2,
            pinned = true,
            program = 0,
            programLabel = "All-Around",
            leftVolumeRaw = 170,
            rightVolumeRaw = 170,
            presetName = SoundPresets.Kind.SPEECH_CLARITY.name,
            eqBass = -1,
            eqMiddle = 2,
            eqTreble = 3,
            crossoverLow = 2,
            crossoverHigh = 5,
            eqBands = listOf(0, -1, 0, 1, 2, 2, 1, 0, -1, 0),
            enhancerPositions = listOf(
                SoundEnhancer.Position.IMPULSE_OFF.name,
                SoundEnhancer.Position.NOISE_MODERATE.name,
            ),
            autoApply = true,
            wifiSsids = listOf("HomeWiFi"),
        )
        val settings = AppSettings(
            themeMode = ThemeMode.OLED.name,
            themePalette = ThemePalette.OCEAN.name,
            surfaceStyle = SurfaceStyle.OUTLINED.name,
            dynamicColor = false,
            linkedVolume = false,
            proDspMode = true,
            fineVolumeMode = true,
            lowBatteryAlertPercent = 15,
            haWebhookUrl = "https://ha.example.com/api/webhook/test",
            haBearerToken = "secret-token",
            haAutoPublish = true,
            buttonWebhookUrl = "https://ha.example.com/api/webhook/btn",
            customProgramNames = mapOf(0 to "Daily", 1 to "Cafe"),
            startupSceneEnabled = true,
            startupSceneId = "sc-home",
            liveUpdateChipMode = LiveChipMode.SCENE.name,
            liveUpdatePrimaryAction = LivePrimaryAction.DIRECT_SCENES.name,
            liveUpdateSceneIds = listOf("sc-home"),
            savedBroadcastCodes = mapOf("Gym TV" to "1234"),
            demoMode = true,
        )
        val buttons = mapOf(
            "${Side.LEFT.name}_${ButtonGesture.SHORT.name}" to MappedAction.PLAY_PAUSE.name,
            "${Side.RIGHT.name}_${ButtonGesture.DOUBLE.name}" to MappedAction.TOGGLE_MUTE.name,
            "${Side.RIGHT.name}_${ButtonGesture.LONG.name}" to MappedAction.AID_DEFAULT.name,
        )

        val backup = SettingsBackupCodec.build(
            settings = settings,
            scenes = listOf(scene),
            buttonMappings = buttons,
            appVersion = "1.4.1",
            exportedAtMs = 1_700_000_000_000L,
            includeSecrets = true,
        )
        val encoded = SettingsBackupCodec.encode(backup)
        val decoded = SettingsBackupCodec.decode(encoded).getOrThrow()

        assertEquals("1.4.1", decoded.appVersion)
        assertTrue(decoded.includesSecrets)
        assertFalse("demoMode must not be exported enabled", decoded.settings.demoMode)
        assertEquals(2, decoded.buttonMappings.size)

        val prepared = SettingsBackupCodec.prepareRestore(
            backup = decoded,
            currentSettings = AppSettings(demoMode = false),
            currentScenes = emptyList(),
            options = RestoreOptions(replaceScenes = true, restoreSecrets = true),
        )

        assertEquals(ThemeMode.OLED.name, prepared.settings.themeMode)
        assertEquals(ThemePalette.OCEAN.name, prepared.settings.themePalette)
        assertEquals(SurfaceStyle.OUTLINED.name, prepared.settings.surfaceStyle)
        assertEquals("https://ha.example.com/api/webhook/test", prepared.settings.haWebhookUrl)
        assertEquals("secret-token", prepared.settings.haBearerToken)
        assertEquals(mapOf("Gym TV" to "1234"), prepared.settings.savedBroadcastCodes)
        assertTrue(prepared.settings.haAutoPublish)
        assertEquals("sc-home", prepared.settings.startupSceneId)
        assertTrue(prepared.settings.startupSceneEnabled)
        assertEquals(listOf("sc-home"), prepared.settings.liveUpdateSceneIds)
        assertEquals(1, prepared.scenes.size)
        assertEquals(scene, prepared.scenes.first())
        assertEquals(2, prepared.buttonMappings.size)
        assertTrue(prepared.restoredSecrets)
    }

    @Test
    fun sanitizedExportStripsSecretsAndRestorePreservesLocalSecrets() {
        val exported = SettingsBackupCodec.build(
            settings = AppSettings(
                themeMode = ThemeMode.DARK.name,
                haWebhookUrl = "https://private.local/webhook",
                haBearerToken = "top-secret",
                haAutoPublish = true,
                buttonWebhookUrl = "https://private.local/btn",
                savedBroadcastCodes = mapOf("Venue" to "pass"),
            ),
            scenes = emptyList(),
            buttonMappings = emptyMap(),
            appVersion = "1.4.1",
            includeSecrets = false,
        )
        assertFalse(exported.includesSecrets)
        assertEquals("", exported.settings.haWebhookUrl)
        assertEquals("", exported.settings.haBearerToken)
        assertEquals("", exported.settings.buttonWebhookUrl)
        assertTrue(exported.settings.savedBroadcastCodes.isEmpty())

        val current = AppSettings(
            haWebhookUrl = "https://my-ha.local/api/webhook/keep",
            haBearerToken = "keep-token",
            buttonWebhookUrl = "https://my-ha.local/btn",
            savedBroadcastCodes = mapOf("Church" to "abcd"),
            demoMode = true,
        )
        val prepared = SettingsBackupCodec.prepareRestore(
            backup = exported,
            currentSettings = current,
            currentScenes = emptyList(),
            options = RestoreOptions(replaceScenes = true, restoreSecrets = true),
        )

        assertFalse(prepared.restoredSecrets)
        assertEquals("https://my-ha.local/api/webhook/keep", prepared.settings.haWebhookUrl)
        assertEquals("keep-token", prepared.settings.haBearerToken)
        assertEquals("https://my-ha.local/btn", prepared.settings.buttonWebhookUrl)
        assertEquals(mapOf("Church" to "abcd"), prepared.settings.savedBroadcastCodes)
        assertTrue("Preserves current device demoMode", prepared.settings.demoMode)
    }

    @Test
    fun mergeScenesKeepsExistingAndUpdatesMatchingIds() {
        val existingA = FavoriteScene(id = "a", name = "Old A", eqBass = 0)
        val existingB = FavoriteScene(id = "b", name = "Local B", eqTreble = 2)
        val incomingA = FavoriteScene(id = "a", name = "Updated A", eqBass = 3)
        val incomingC = FavoriteScene(id = "c", name = "New C", eqMiddle = 1)

        val backup = SettingsBackupCodec.build(
            settings = AppSettings(liveUpdateSceneIds = listOf("a", "c", "missing-id")),
            scenes = listOf(incomingA, incomingC),
            buttonMappings = emptyMap(),
            appVersion = "1.4.1",
        )
        val merged = SettingsBackupCodec.prepareRestore(
            backup = backup,
            currentSettings = AppSettings(),
            currentScenes = listOf(existingA, existingB),
            options = RestoreOptions(replaceScenes = false),
        )

        assertEquals(listOf("a", "b", "c"), merged.scenes.map { it.id })
        assertEquals("Updated A", merged.scenes[0].name)
        assertEquals(3, merged.scenes[0].eqBass)
        assertEquals(listOf("a", "c"), merged.settings.liveUpdateSceneIds)
    }

    @Test
    fun sanitizeGuardsInvalidEnumsBoundsAndOrphanSceneReferences() {
        val dirtyBackup = SettingsBackup(
            format = SettingsBackupCodec.FORMAT_ID,
            schemaVersion = SettingsBackupCodec.SCHEMA_VERSION,
            appVersion = "1.4.1",
            includesSecrets = true,
            settings = AppSettings(
                themeMode = "UNKNOWN_THEME",
                themePalette = "NEON_FUTURE",
                surfaceStyle = "GLASS_FUTURE",
                lowBatteryAlertPercent = 99,
                frequentDropAlertThreshold = 0,
                autoNoiseSuggestDb = 200,
                haWebhookUrl = "",
                haAutoPublish = true,
                startupSceneEnabled = true,
                startupSceneId = "nonexistent",
                liveUpdateSceneIds = listOf("nonexistent", "valid"),
            ),
            scenes = listOf(
                FavoriteScene(id = "blank", name = "   "),
                FavoriteScene(
                    id = "valid",
                    name = "  Cafe  ",
                    eqBass = 42,
                    eqMiddle = -20,
                    eqTreble = 4,
                    eqBands = listOf(10, -10, 0, 1, 2, 3, 4, 5, 6, -6),
                    enhancerPositions = listOf("IMPULSE_OFF", "FUTURE_ENHANCER"),
                    presetName = "UNKNOWN_PRESET",
                    geofenceRadiusM = 5,
                    scheduleStartMin = 9999,
                ),
            ),
            buttonMappings = mapOf(
                "LEFT_SHORT" to "FUTURE_ACTION",
                "INVALID_KEY" to "PLAY_PAUSE",
                "RIGHT_LONG" to MappedAction.PLAY_PAUSE.name,
            ),
        )

        val prepared = SettingsBackupCodec.prepareRestore(
            backup = dirtyBackup,
            currentSettings = AppSettings(),
            currentScenes = emptyList(),
        )

        assertEquals(ThemeMode.SYSTEM.name, prepared.settings.themeMode)
        assertEquals(ThemePalette.GRAPHITE.name, prepared.settings.themePalette)
        assertEquals(SurfaceStyle.TONAL.name, prepared.settings.surfaceStyle)
        assertEquals(50, prepared.settings.lowBatteryAlertPercent)
        assertEquals(1, prepared.settings.frequentDropAlertThreshold)
        assertEquals(100, prepared.settings.autoNoiseSuggestDb)
        assertFalse(prepared.settings.haAutoPublish)
        assertNull(prepared.settings.startupSceneId)
        assertFalse(prepared.settings.startupSceneEnabled)
        assertEquals(listOf("valid"), prepared.settings.liveUpdateSceneIds)

        assertEquals(1, prepared.scenes.size)
        val sc = prepared.scenes.single()
        assertEquals("Cafe", sc.name)
        assertEquals(6, sc.eqBass)
        assertEquals(-6, sc.eqMiddle)
        assertEquals(listOf(6, -6, 0, 1, 2, 3, 4, 5, 6, -6), sc.eqBands)
        assertEquals(listOf("IMPULSE_OFF"), sc.enhancerPositions)
        assertNull(sc.presetName)
        assertEquals(50, sc.geofenceRadiusM)
        assertEquals(1439, sc.scheduleStartMin)

        assertEquals(mapOf("RIGHT_LONG" to MappedAction.PLAY_PAUSE.name), prepared.buttonMappings)
    }

    @Test
    fun decodeRejectsMalformedWrongFormatAndFutureSchema() {
        assertTrue(SettingsBackupCodec.decode("").isFailure)
        assertTrue(SettingsBackupCodec.decode("{not json").isFailure)
        assertTrue(SettingsBackupCodec.decode("""{"format":"something-else","schemaVersion":1}""").isFailure)
        assertTrue(
            SettingsBackupCodec.decode(
                """{"format":"${SettingsBackupCodec.FORMAT_ID}","schemaVersion":99}""",
            ).isFailure,
        )
    }
}
