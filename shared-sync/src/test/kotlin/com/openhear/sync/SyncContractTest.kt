package com.openhear.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class SyncContractTest {

    @Test
    fun snapshotRoundTrip() {
        val sample = WearStateSnapshot.sampleDemo()
        val encoded = sample.encode()
        val decoded = WearStateSnapshot.decode(encoded)
        assertNotNull(decoded)
        assertEquals(sample.activeProgramName, decoded!!.activeProgramName)
        assertEquals(sample.left?.batteryPercent, decoded.left?.batteryPercent)
        assertEquals(sample.right?.batteryPercent, decoded.right?.batteryPercent)
        assertEquals(sample.programs.size, decoded.programs.size)
        assertEquals(sample.sound?.treble, decoded.sound?.treble)
    }

    @Test
    fun commandRoundTrip() {
        val cmd = WearCommand(type = WearCommand.SET_EQ, intArg = -2, intArg2 = 3, intArg3 = 5)
        val decoded = WearCommand.decode(cmd.encode())
        assertEquals(cmd, decoded)
    }
}
