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

    @Test
    fun matchesAnonymizedBleHeadsetAddressBySuffix() {
        val known = setOf("42:75:31:3E:22:BD", "7C:2C:9A:86:EE:07")
        assertTrue(AudioRoutingPolicy.isAnonymizedAddress("XX:XX:XX:XX:22:BD"))
        assertFalse(AudioRoutingPolicy.isAnonymizedAddress("42:75:31:3E:22:BD"))
        assertTrue(
            AudioRoutingPolicy.matchesHearingAidOutput(
                AudioRoutingPolicy.TYPE_BLE_HEADSET,
                "XX:XX:XX:XX:EE:07",
                known,
            ),
        )
        assertFalse(
            AudioRoutingPolicy.matchesHearingAidOutput(
                AudioRoutingPolicy.TYPE_BLE_HEADSET,
                "XX:XX:XX:XX:99:99",
                known,
            ),
        )
    }

    @Test
    fun expandsBinauralTargetsAcrossBothCsipEars() {
        val known = setOf("42:75:31:3E:22:BD", "7c:2c:9a:86:ee:07")

        // When only the Left LE Audio CSIP lead is exposed by AudioManager, BOTH Left and Right
        // ears must be targeted as TYPE_BLE_HEADSET so a CSIP lead swap never bypasses routing.
        val leTargets = AudioRoutingPolicy.buildTargetAidDevices(
            connectedAids = listOf(
                AudioRoutingPolicy.AidRoutingTarget(AudioRoutingPolicy.TYPE_BLE_HEADSET, "42:75:31:3E:22:BD"),
            ),
            knownAidAddresses = known,
        )
        assertEquals(
            listOf(
                AudioRoutingPolicy.AidRoutingTarget(AudioRoutingPolicy.TYPE_BLE_HEADSET, "42:75:31:3E:22:BD"),
                AudioRoutingPolicy.AidRoutingTarget(AudioRoutingPolicy.TYPE_BLE_HEADSET, "7C:2C:9A:86:EE:07"),
            ),
            leTargets,
        )

        // Anonymized connected addresses are not emitted raw; real known MACs are used instead.
        val anonTargets = AudioRoutingPolicy.buildTargetAidDevices(
            connectedAids = listOf(
                AudioRoutingPolicy.AidRoutingTarget(AudioRoutingPolicy.TYPE_BLE_HEADSET, "XX:XX:XX:XX:22:BD"),
            ),
            knownAidAddresses = known,
        )
        assertEquals(leTargets, anonTargets)

        // ASHA hearing aids expand only TYPE_HEARING_AID.
        val ashaTargets = AudioRoutingPolicy.buildTargetAidDevices(
            connectedAids = listOf(
                AudioRoutingPolicy.AidRoutingTarget(AudioRoutingPolicy.TYPE_HEARING_AID, "42:75:31:3E:22:BD"),
            ),
            knownAidAddresses = known,
        )
        assertEquals(
            listOf(
                AudioRoutingPolicy.AidRoutingTarget(AudioRoutingPolicy.TYPE_HEARING_AID, "42:75:31:3E:22:BD"),
                AudioRoutingPolicy.AidRoutingTarget(AudioRoutingPolicy.TYPE_HEARING_AID, "7C:2C:9A:86:EE:07"),
            ),
            ashaTargets,
        )

        // When no aids are currently connected, both BLE_HEADSET and HEARING_AID targets are emitted.
        val disconnectedTargets = AudioRoutingPolicy.buildTargetAidDevices(
            connectedAids = emptyList(),
            knownAidAddresses = setOf("42:75:31:3E:22:BD"),
        )
        assertEquals(
            listOf(
                AudioRoutingPolicy.AidRoutingTarget(AudioRoutingPolicy.TYPE_BLE_HEADSET, "42:75:31:3E:22:BD"),
                AudioRoutingPolicy.AidRoutingTarget(AudioRoutingPolicy.TYPE_HEARING_AID, "42:75:31:3E:22:BD"),
            ),
            disconnectedTargets,
        )
    }

    @Test
    fun settingsSecureTakesPrecedenceOverStaleAudioServiceState() {
        // Explicit Settings.Secure = 0 (AUTO) must stay Hearing aids even if an orphaned peer ear
        // lingers in AudioDeviceInventory's non-default list.
        assertEquals(
            AudioRoutingPolicy.ROUTING_AUTO,
            AudioRoutingPolicy.resolveEffectiveRawValue(
                settingsReadOk = true,
                settingsValue = AudioRoutingPolicy.ROUTING_AUTO,
                audioServiceDisabled = true,
                fallbackRawValue = AudioRoutingPolicy.ROUTING_BUILTIN_DEVICE,
            ),
        )
        // Unset Settings.Secure (null) still resolves cleanly to AUTO.
        assertEquals(
            AudioRoutingPolicy.ROUTING_AUTO,
            AudioRoutingPolicy.resolveEffectiveRawValue(
                settingsReadOk = true,
                settingsValue = null,
                audioServiceDisabled = true,
                fallbackRawValue = AudioRoutingPolicy.ROUTING_BUILTIN_DEVICE,
            ),
        )
        // Explicit Settings.Secure = 2 (BUILTIN) stays Phone even if AudioService is transiently clear.
        assertEquals(
            AudioRoutingPolicy.ROUTING_BUILTIN_DEVICE,
            AudioRoutingPolicy.resolveEffectiveRawValue(
                settingsReadOk = true,
                settingsValue = AudioRoutingPolicy.ROUTING_BUILTIN_DEVICE,
                audioServiceDisabled = false,
                fallbackRawValue = AudioRoutingPolicy.ROUTING_AUTO,
            ),
        )
        // Only when Settings.Secure read fails do we fall back to IAudioService inspection.
        assertEquals(
            AudioRoutingPolicy.ROUTING_BUILTIN_DEVICE,
            AudioRoutingPolicy.resolveEffectiveRawValue(
                settingsReadOk = false,
                settingsValue = null,
                audioServiceDisabled = true,
                fallbackRawValue = AudioRoutingPolicy.ROUTING_AUTO,
            ),
        )
        assertEquals(
            AudioRoutingPolicy.ROUTING_AUTO,
            AudioRoutingPolicy.resolveEffectiveRawValue(
                settingsReadOk = false,
                settingsValue = null,
                audioServiceDisabled = false,
                fallbackRawValue = AudioRoutingPolicy.ROUTING_BUILTIN_DEVICE,
            ),
        )
    }

    @Test
    fun activeDeviceSuppressionCoversBothOffAndCallScopedModes() {
        // Both Media & Calls OFF -> always suppress active LE Audio/ASHA even in MODE_NORMAL
        assertTrue(
            AudioRoutingPolicy.shouldSuppressAidActiveDevice(
                mediaToAids = false,
                callsToAids = false,
                audioMode = AudioRoutingPolicy.AUDIO_MODE_NORMAL,
                commDeviceIsAid = false,
            ),
        )

        // Media ON, Calls OFF -> stay active in MODE_NORMAL, suppress immediately on call/comm/ringtone
        assertFalse(
            AudioRoutingPolicy.shouldSuppressAidActiveDevice(
                mediaToAids = true,
                callsToAids = false,
                audioMode = AudioRoutingPolicy.AUDIO_MODE_NORMAL,
                commDeviceIsAid = false,
            ),
        )
        for (mode in listOf(
            AudioRoutingPolicy.AUDIO_MODE_RINGTONE,
            AudioRoutingPolicy.AUDIO_MODE_IN_CALL,
            AudioRoutingPolicy.AUDIO_MODE_IN_COMMUNICATION,
            AudioRoutingPolicy.AUDIO_MODE_CALL_SCREENING,
        )) {
            assertTrue(
                "Expected suppression in audio mode $mode",
                AudioRoutingPolicy.shouldSuppressAidActiveDevice(
                    mediaToAids = true,
                    callsToAids = false,
                    audioMode = mode,
                    commDeviceIsAid = false,
                ),
            )
        }
        // Direct setCommunicationDevice() app (e.g. Home Assistant voice) while still MODE_NORMAL
        assertTrue(
            AudioRoutingPolicy.shouldSuppressAidActiveDevice(
                mediaToAids = true,
                callsToAids = false,
                audioMode = AudioRoutingPolicy.AUDIO_MODE_NORMAL,
                commDeviceIsAid = true,
            ),
        )

        // Media OFF, Calls ON -> suppress while idle or when a camera/media app (e.g. UniFi Protect)
        // hijacks MODE_IN_COMMUNICATION + setCommunicationDevice while playing USAGE_MEDIA,
        // and reactivate immediately ONLY for real cellular/Telecom/VoIP calls!
        assertTrue(
            AudioRoutingPolicy.shouldSuppressAidActiveDevice(
                mediaToAids = false,
                callsToAids = true,
                audioMode = AudioRoutingPolicy.AUDIO_MODE_NORMAL,
                commDeviceIsAid = false,
            ),
        )
        // UniFi Protect: MODE_IN_COMMUNICATION + USAGE_MEDIA + setCommunicationDevice, NOT a Telecom call -> stay suppressed
        assertTrue(
            AudioRoutingPolicy.shouldSuppressAidActiveDevice(
                mediaToAids = false,
                callsToAids = true,
                audioMode = AudioRoutingPolicy.AUDIO_MODE_IN_COMMUNICATION,
                commDeviceIsAid = true,
                telecomInCall = false,
                hasVoiceCommPlayback = false,
                hasMediaPlayback = true,
            ),
        )
        // Home Assistant idle communication client without active call -> stay suppressed
        assertTrue(
            AudioRoutingPolicy.shouldSuppressAidActiveDevice(
                mediaToAids = false,
                callsToAids = true,
                audioMode = AudioRoutingPolicy.AUDIO_MODE_NORMAL,
                commDeviceIsAid = true,
                telecomInCall = false,
                hasVoiceCommPlayback = false,
                hasMediaPlayback = false,
            ),
        )
        // Cellular SIM call (MODE_RINGTONE / MODE_IN_CALL) -> reactivate hearing aids!
        assertFalse(
            AudioRoutingPolicy.shouldSuppressAidActiveDevice(
                mediaToAids = false,
                callsToAids = true,
                audioMode = AudioRoutingPolicy.AUDIO_MODE_RINGTONE,
                commDeviceIsAid = false,
            ),
        )
        assertFalse(
            AudioRoutingPolicy.shouldSuppressAidActiveDevice(
                mediaToAids = false,
                callsToAids = true,
                audioMode = AudioRoutingPolicy.AUDIO_MODE_IN_CALL,
                commDeviceIsAid = false,
            ),
        )
        // Telecom VoIP call (Google Meet / WhatsApp / Teams) -> reactivate hearing aids!
        assertFalse(
            AudioRoutingPolicy.shouldSuppressAidActiveDevice(
                mediaToAids = false,
                callsToAids = true,
                audioMode = AudioRoutingPolicy.AUDIO_MODE_IN_COMMUNICATION,
                commDeviceIsAid = false,
                telecomInCall = true,
            ),
        )
        // Non-Telecom VoIP call (e.g. Discord playing USAGE_VOICE_COMMUNICATION without USAGE_MEDIA) -> reactivate!
        assertFalse(
            AudioRoutingPolicy.shouldSuppressAidActiveDevice(
                mediaToAids = false,
                callsToAids = true,
                audioMode = AudioRoutingPolicy.AUDIO_MODE_IN_COMMUNICATION,
                commDeviceIsAid = false,
                telecomInCall = false,
                hasVoiceCommPlayback = true,
                hasMediaPlayback = false,
            ),
        )

        // Both ON -> never suppress LE Audio active device
        assertFalse(
            AudioRoutingPolicy.shouldSuppressAidActiveDevice(
                mediaToAids = true,
                callsToAids = true,
                audioMode = AudioRoutingPolicy.AUDIO_MODE_IN_COMMUNICATION,
                commDeviceIsAid = true,
            ),
        )
    }

    @Test
    fun activeDeviceEnforcementDelaysPrioritizeCallStartOverTeardown() {
        // Media ON, Calls OFF: suppress immediately (0ms) at call start, settle 900ms after call ends
        assertEquals(0L, AudioRoutingPolicy.activeDeviceEnforcementDelayMs(mediaToAids = true, callsToAids = false, shouldSuppress = true))
        assertEquals(900L, AudioRoutingPolicy.activeDeviceEnforcementDelayMs(mediaToAids = true, callsToAids = false, shouldSuppress = false))

        // Media OFF, Calls ON: restore immediately (0ms) at call start, settle 900ms after call ends
        assertEquals(0L, AudioRoutingPolicy.activeDeviceEnforcementDelayMs(mediaToAids = false, callsToAids = true, shouldSuppress = false))
        assertEquals(900L, AudioRoutingPolicy.activeDeviceEnforcementDelayMs(mediaToAids = false, callsToAids = true, shouldSuppress = true))

        // Both OFF or Both ON: always immediate
        assertEquals(0L, AudioRoutingPolicy.activeDeviceEnforcementDelayMs(mediaToAids = false, callsToAids = false, shouldSuppress = true))
        assertEquals(0L, AudioRoutingPolicy.activeDeviceEnforcementDelayMs(mediaToAids = true, callsToAids = true, shouldSuppress = false))
    }

    @Test
    fun distinguishesOtherBluetoothAudioOutputsFromHearingAids() {
        val known = setOf("42:75:31:3E:22:BD", "7C:2C:9A:86:EE:07")
        // Car Bluetooth A2DP / SCO are other BT outputs -> never steal active device from them
        assertTrue(AudioRoutingPolicy.isOtherBluetoothAudioOutput(AudioRoutingPolicy.TYPE_BLUETOOTH_A2DP, "02:0D:E1:D3:D3:9D", known))
        assertTrue(AudioRoutingPolicy.isOtherBluetoothAudioOutput(AudioRoutingPolicy.TYPE_BLUETOOTH_SCO, "02:0D:E1:D3:D3:9D", known))
        // Non-hearing-aid LE Audio earbuds are other BT outputs
        assertTrue(AudioRoutingPolicy.isOtherBluetoothAudioOutput(AudioRoutingPolicy.TYPE_BLE_HEADSET, "11:22:33:44:55:66", known))
        // User's own LE Audio hearing aids and built-in speaker are NOT other BT outputs
        assertFalse(AudioRoutingPolicy.isOtherBluetoothAudioOutput(AudioRoutingPolicy.TYPE_BLE_HEADSET, "42:75:31:3E:22:BD", known))
        assertFalse(AudioRoutingPolicy.isOtherBluetoothAudioOutput(AudioRoutingPolicy.TYPE_HEARING_AID, "7C:2C:9A:86:EE:07", known))
        assertFalse(AudioRoutingPolicy.isOtherBluetoothAudioOutput(AudioRoutingPolicy.TYPE_BUILTIN_SPEAKER, "", known))
    }

    @Test
    fun profileConnectionPolicyGuardsAvoidTouchingUnusedProfiles() {
        // Only forbid a profile that is currently allowed or connected
        assertTrue(AudioRoutingPolicy.shouldForbidProfilePolicy(AudioRoutingPolicy.CONNECTION_POLICY_ALLOWED, isConnected = false))
        assertTrue(AudioRoutingPolicy.shouldForbidProfilePolicy(AudioRoutingPolicy.CONNECTION_POLICY_FORBIDDEN, isConnected = true))
        assertTrue(AudioRoutingPolicy.shouldForbidProfilePolicy(null, isConnected = true))
        assertFalse(AudioRoutingPolicy.shouldForbidProfilePolicy(AudioRoutingPolicy.CONNECTION_POLICY_FORBIDDEN, isConnected = false))
        assertFalse(AudioRoutingPolicy.shouldForbidProfilePolicy(AudioRoutingPolicy.CONNECTION_POLICY_UNKNOWN, isConnected = false))
        assertFalse(AudioRoutingPolicy.shouldForbidProfilePolicy(null, isConnected = false))

        // Only restore profiles previously forbidden by OpenHear (never enable ASHA on LE Audio aids)
        assertTrue(AudioRoutingPolicy.shouldRestoreProfilePolicy(AudioRoutingPolicy.CONNECTION_POLICY_FORBIDDEN, forbiddenByApp = true))
        assertTrue(AudioRoutingPolicy.shouldRestoreProfilePolicy(null, forbiddenByApp = true))
        assertFalse(AudioRoutingPolicy.shouldRestoreProfilePolicy(AudioRoutingPolicy.CONNECTION_POLICY_ALLOWED, forbiddenByApp = true))
        assertFalse(AudioRoutingPolicy.shouldRestoreProfilePolicy(AudioRoutingPolicy.CONNECTION_POLICY_FORBIDDEN, forbiddenByApp = false))
    }
}
