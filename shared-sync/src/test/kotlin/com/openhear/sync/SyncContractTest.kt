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

    @Test
    fun audioRoutingSnapshotAndCommandsRoundTrip() {
        val sample = WearStateSnapshot.sampleDemo().copy(
            mediaRoutingToAids = false,
            callRoutingToAids = true,
            routingControlAvailable = true,
        )
        val decoded = WearStateSnapshot.decode(sample.encode())
        assertNotNull(decoded)
        assertEquals(false, decoded!!.mediaRoutingToAids)
        assertEquals(true, decoded.callRoutingToAids)
        assertEquals(true, decoded.routingControlAvailable)

        // Legacy snapshot JSON without routing fields defaults safely
        val legacy = WearStateSnapshot.decode("""{"activeProgramName":"All-Around","volumeStep":9}""")
        assertNotNull(legacy)
        assertEquals(true, legacy!!.mediaRoutingToAids)
        assertEquals(true, legacy.callRoutingToAids)
        assertEquals(false, legacy.routingControlAvailable)

        val mediaCmd = WearCommand(type = WearCommand.SET_MEDIA_ROUTING, boolArg = false)
        assertEquals(mediaCmd, WearCommand.decode(mediaCmd.encode()))
        val callCmd = WearCommand(type = WearCommand.SET_CALL_ROUTING, boolArg = true)
        assertEquals(callCmd, WearCommand.decode(callCmd.encode()))
    }
}
