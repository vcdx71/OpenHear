package com.openhear.app.ble

import com.openhear.protocol.Auracast
import com.openhear.protocol.Gn
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GattPolicyTest {

    @Test
    fun marksAllLeAudioServicesIncludingBassAsRestricted() {
        assertTrue(GattPolicy.isRestrictedService(Auracast.BASS_SERVICE))
        assertTrue(GattPolicy.isRestrictedService(Gn.BASS_SERVICE))
        assertTrue(GattPolicy.isRestrictedService(Gn.VCS_SERVICE))
        assertTrue(GattPolicy.isRestrictedService(Gn.HAP_SERVICE))
    }

    @Test
    fun allowsGnControlBatteryAndDeviceInfoServices() {
        assertFalse(GattPolicy.isRestrictedService(null))
        assertFalse(GattPolicy.isRestrictedService(Gn.SERVICE))
        assertFalse(GattPolicy.isRestrictedService(Gn.LEA_SERVICE))
        assertFalse(GattPolicy.isRestrictedService(Gn.BAS_SERVICE))
        assertFalse(GattPolicy.isRestrictedService(Gn.DIS_SERVICE))
        assertFalse(GattPolicy.isRestrictedService(Gn.OTC_SERVICE))
        assertFalse(GattPolicy.isRestrictedService(Gn.ASHA_SERVICE))
    }

    @Test
    fun identifiesBusyWriteStatusAndResetThreshold() {
        assertTrue(GattPolicy.isBusyWriteStatus(201))
        assertFalse(GattPolicy.isBusyWriteStatus(0))
        assertFalse(GattPolicy.isBusyWriteStatus(133))

        assertFalse(GattPolicy.shouldResetWedgedGatt(0))
        assertFalse(GattPolicy.shouldResetWedgedGatt(1))
        assertTrue(GattPolicy.shouldResetWedgedGatt(2))
        assertTrue(GattPolicy.shouldResetWedgedGatt(5))
    }

    @Test
    fun recognizesLinkEncryptionFailureStatusCodes() {
        assertTrue(GattPolicy.isLinkEncryptionFailure(GattPolicy.GATT_INSUFFICIENT_AUTHENTICATION))
        assertTrue(GattPolicy.isLinkEncryptionFailure(GattPolicy.GATT_INSUFFICIENT_ENCRYPTION))
        assertTrue(GattPolicy.isLinkEncryptionFailure(GattPolicy.GATT_AUTH_FAIL))
        assertFalse(GattPolicy.isLinkEncryptionFailure(0))
        assertFalse(GattPolicy.isLinkEncryptionFailure(8))
        assertFalse(GattPolicy.isLinkEncryptionFailure(133))
        assertFalse(GattPolicy.isLinkEncryptionFailure(201))
    }

    @Test
    fun flagsStalledLinkAtThreshold() {
        assertFalse(GattPolicy.shouldFlagStalledLink(0))
        assertFalse(GattPolicy.shouldFlagStalledLink(1))
        assertTrue(GattPolicy.shouldFlagStalledLink(2))
        assertTrue(GattPolicy.shouldFlagStalledLink(3))
    }

    @Test
    fun autoResetBluetoothLinkEnforcesGuardsAndCooldown() {
        val t0 = 1_000_000L
        assertTrue(
            GattPolicy.shouldAutoResetBluetoothLink(
                consecutiveStallFailures = 3,
                nowMs = t0,
                lastResetMs = 0L,
                isCallOrMediaActive = false,
                isSystemConnected = true,
                hasShizuku = true,
            ),
        )
        // Below failure threshold
        assertFalse(
            GattPolicy.shouldAutoResetBluetoothLink(
                consecutiveStallFailures = 2,
                nowMs = t0,
                lastResetMs = 0L,
                isCallOrMediaActive = false,
                isSystemConnected = true,
                hasShizuku = true,
            ),
        )
        // Blocked during active call or media playback
        assertFalse(
            GattPolicy.shouldAutoResetBluetoothLink(
                consecutiveStallFailures = 4,
                nowMs = t0,
                lastResetMs = 0L,
                isCallOrMediaActive = true,
                isSystemConnected = true,
                hasShizuku = true,
            ),
        )
        // Blocked when aids are not connected in system Bluetooth (e.g. in charger / out of range)
        assertFalse(
            GattPolicy.shouldAutoResetBluetoothLink(
                consecutiveStallFailures = 4,
                nowMs = t0,
                lastResetMs = 0L,
                isCallOrMediaActive = false,
                isSystemConnected = false,
                hasShizuku = true,
            ),
        )
        // Blocked without Shizuku
        assertFalse(
            GattPolicy.shouldAutoResetBluetoothLink(
                consecutiveStallFailures = 4,
                nowMs = t0,
                lastResetMs = 0L,
                isCallOrMediaActive = false,
                isSystemConnected = true,
                hasShizuku = false,
            ),
        )
        // Cooldown respected until AUTO_BT_RESET_COOLDOWN_MS elapses
        assertFalse(
            GattPolicy.shouldAutoResetBluetoothLink(
                consecutiveStallFailures = 4,
                nowMs = t0 + GattPolicy.AUTO_BT_RESET_COOLDOWN_MS - 1L,
                lastResetMs = t0,
                isCallOrMediaActive = false,
                isSystemConnected = true,
                hasShizuku = true,
            ),
        )
        assertTrue(
            GattPolicy.shouldAutoResetBluetoothLink(
                consecutiveStallFailures = 3,
                nowMs = t0 + GattPolicy.AUTO_BT_RESET_COOLDOWN_MS,
                lastResetMs = t0,
                isCallOrMediaActive = false,
                isSystemConnected = true,
                hasShizuku = true,
            ),
        )
    }
}
