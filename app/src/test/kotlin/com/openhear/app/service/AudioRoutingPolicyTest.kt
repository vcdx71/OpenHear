package com.openhear.app.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioRoutingPolicyTest {

    @Test
    fun routingRawValuesMapCleanly() {
        assertTrue(AudioRoutingPolicy.isRoutedToAids(AudioRoutingPolicy.ROUTING_AUTO))
        assertTrue(AudioRoutingPolicy.isRoutedToAids(AudioRoutingPolicy.ROUTING_HEARING_DEVICE))
        assertFalse(AudioRoutingPolicy.isRoutedToAids(AudioRoutingPolicy.ROUTING_BUILTIN_DEVICE))

        assertEquals(AudioRoutingPolicy.ROUTING_AUTO, AudioRoutingPolicy.targetRawValue(true))
        assertEquals(AudioRoutingPolicy.ROUTING_BUILTIN_DEVICE, AudioRoutingPolicy.targetRawValue(false))
    }

    @Test
    fun matchesOnlyGenuineHearingAidOutputs() {
        val known = setOf("42:75:31:3E:22:BD", "7C:2C:9A:86:EE:07")

        // ASHA hearing aid always matches
        assertTrue(
            AudioRoutingPolicy.matchesHearingAidOutput(
                AudioRoutingPolicy.TYPE_HEARING_AID,
                "AA:BB:CC:DD:EE:FF",
                emptySet(),
            ),
        )
        // LE Audio hearing aid matches case-insensitively by address
        assertTrue(
            AudioRoutingPolicy.matchesHearingAidOutput(
                AudioRoutingPolicy.TYPE_BLE_HEADSET,
                "7c:2c:9a:86:ee:07",
                known,
            ),
        )
        // Regular LE Audio earbuds MUST NOT match
        assertFalse(
            AudioRoutingPolicy.matchesHearingAidOutput(
                AudioRoutingPolicy.TYPE_BLE_HEADSET,
                "11:22:33:44:55:66",
                known,
            ),
        )
        // Built-in speaker never matches
        assertFalse(
            AudioRoutingPolicy.matchesHearingAidOutput(
                AudioRoutingPolicy.TYPE_BUILTIN_SPEAKER,
                "",
                known,
            ),
        )
    }

    @Test
    fun resolvesDynamicStrategiesAndFallsBackWhenEmpty() {
        val strategies = listOf(
            AudioRoutingPolicy.StrategyDescriptor(id = 10, supportedUsages = setOf(1)), // USAGE_MEDIA = 1
            AudioRoutingPolicy.StrategyDescriptor(id = 11, supportedUsages = setOf(2)), // USAGE_VOICE_COMMUNICATION = 2
            AudioRoutingPolicy.StrategyDescriptor(id = 14, supportedUsages = setOf(3)), // SIGNALLING = 3
            AudioRoutingPolicy.StrategyDescriptor(id = 17, supportedUsages = setOf(11)), // ACCESSIBILITY = 11
        )
        assertEquals(
            listOf(10, 14, 17),
            AudioRoutingPolicy.resolveStrategyIds(
                strategies,
                targetUsages = intArrayOf(1, 11, 3),
                fallbackIds = AudioRoutingPolicy.FALLBACK_MEDIA_STRATEGY_IDS,
            ),
        )
        assertEquals(
            listOf(11),
            AudioRoutingPolicy.resolveStrategyIds(
                strategies,
                targetUsages = intArrayOf(2),
                fallbackIds = AudioRoutingPolicy.FALLBACK_CALL_STRATEGY_IDS,
            ),
        )
        assertEquals(
            listOf(0, 4, 7),
            AudioRoutingPolicy.resolveStrategyIds(
                emptyList(),
                targetUsages = intArrayOf(1, 11, 3),
                fallbackIds = AudioRoutingPolicy.FALLBACK_MEDIA_STRATEGY_IDS,
            ),
        )
    }

    @Test
    fun choosesEarpieceOnPhonesAndSpeakerOnTablets() {
        assertEquals(
            AudioRoutingPolicy.TYPE_BUILTIN_EARPIECE,
            AudioRoutingPolicy.chooseCallFallbackOutputType(
                setOf(AudioRoutingPolicy.TYPE_BUILTIN_SPEAKER, AudioRoutingPolicy.TYPE_BUILTIN_EARPIECE),
            ),
        )
        assertEquals(
            AudioRoutingPolicy.TYPE_BUILTIN_SPEAKER,
            AudioRoutingPolicy.chooseCallFallbackOutputType(
                setOf(AudioRoutingPolicy.TYPE_BUILTIN_SPEAKER, AudioRoutingPolicy.TYPE_BLE_HEADSET),
            ),
        )
    }

    @Test
    fun evaluatesShizukuLifecycleStates() {
        assertEquals(
            ShizukuBridgeStatus.NotInstalled,
            ShizukuStatusEvaluator.evaluate(false, false, false, false, false, false),
        )
        assertEquals(
            ShizukuBridgeStatus.NotRunning,
            ShizukuStatusEvaluator.evaluate(true, false, false, false, false, false),
        )
        assertTrue(
            ShizukuStatusEvaluator.evaluate(true, true, true, false, false, false) is ShizukuBridgeStatus.Unsupported,
        )
        assertEquals(
            ShizukuBridgeStatus.PermissionRequired,
            ShizukuStatusEvaluator.evaluate(true, true, false, false, false, false),
        )
        assertEquals(
            ShizukuBridgeStatus.PermissionDenied,
            ShizukuStatusEvaluator.evaluate(true, true, false, false, true, false),
        )
        assertTrue(
            ShizukuStatusEvaluator.evaluate(true, true, false, true, false, false) is ShizukuBridgeStatus.Unsupported,
        )
        assertEquals(
            ShizukuBridgeStatus.Active,
            ShizukuStatusEvaluator.evaluate(true, true, false, true, false, true),
        )
    }

    @Test
    fun routingStateLabelsAndCapabilities() {
        val state = AudioRoutingState(
            mediaToAids = true,
            callsToAids = false,
            stateKnown = true,
            shizuku = ShizukuBridgeStatus.Active,
        )
        assertTrue(state.canToggleDirectly)
        assertEquals("Hearing aids", state.destinationLabel(RoutingChannel.MEDIA))
        assertEquals("Phone", state.destinationLabel(RoutingChannel.CALLS))

        val fallbackKnown = AudioRoutingState(
            mediaToAids = false,
            callsToAids = true,
            stateKnown = true,
            shizuku = ShizukuBridgeStatus.NotInstalled,
            demoMode = false,
        )
        assertFalse(fallbackKnown.canToggleDirectly)
        assertEquals("Phone speaker", fallbackKnown.destinationLabel(RoutingChannel.MEDIA))
        assertTrue(fallbackKnown.copy(demoMode = true).canToggleDirectly)

        val fallbackUnknown = AudioRoutingState(
            stateKnown = false,
            shizuku = ShizukuBridgeStatus.NotInstalled,
            demoMode = false,
        )
        assertEquals("Android Settings", fallbackUnknown.destinationLabel(RoutingChannel.MEDIA))
        assertEquals("Android Settings", fallbackUnknown.destinationLabel(RoutingChannel.CALLS))
    }

    @Test
    fun parsesSettingsGetStdoutCleanly() {
        assertEquals(0, AudioRoutingPolicy.parseSecureIntOutput("0\n"))
        assertEquals(1, AudioRoutingPolicy.parseSecureIntOutput(" 1 "))
        assertEquals(2, AudioRoutingPolicy.parseSecureIntOutput("2\r\n"))
        assertEquals(null, AudioRoutingPolicy.parseSecureIntOutput("null\n"))
        assertEquals(null, AudioRoutingPolicy.parseSecureIntOutput(""))
        assertEquals(null, AudioRoutingPolicy.parseSecureIntOutput("invalid"))
    }

    @Test
    fun infersDisabledStateFromAudioServiceLists() {
        val known = setOf("42:75:31:3E:22:BD")
        assertTrue(
            AudioRoutingPolicy.inferMediaDisabledFromAudioService(
                nonDefaultDevices = listOf(AudioRoutingPolicy.TYPE_BLE_HEADSET to "42:75:31:3E:22:BD"),
                preferredTypes = emptySet(),
                knownAidAddresses = known,
            ),
        )
        assertFalse(
            AudioRoutingPolicy.inferMediaDisabledFromAudioService(
                nonDefaultDevices = listOf(AudioRoutingPolicy.TYPE_BLE_HEADSET to "11:22:33:44:55:66"),
                preferredTypes = emptySet(),
                knownAidAddresses = known,
            ),
        )
        assertTrue(
            AudioRoutingPolicy.inferCallsDisabledFromAudioService(
                nonDefaultDevices = emptyList(),
                preferredTypes = setOf(AudioRoutingPolicy.TYPE_BUILTIN_EARPIECE),
                knownAidAddresses = known,
            ),
        )
        assertFalse(
            AudioRoutingPolicy.inferCallsDisabledFromAudioService(
                nonDefaultDevices = emptyList(),
                preferredTypes = emptySet(),
                knownAidAddresses = known,
            ),
        )
    }
}
