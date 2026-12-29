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
}
