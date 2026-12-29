package com.openhear.app.ble

import com.openhear.protocol.Handles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HandleInspectorTest {

    @Test
    fun formatsHexAndPrintableAsciiSelectively() {
        val textEntry = HandleInspector.fromBytes(Handles.PROGRAM_NAME, "Hear in Noise\u0000\u0000".toByteArray())
        assertTrue(textEntry.isReadable)
        assertEquals("Hear in Noise", textEntry.ascii)
        assertTrue(textEntry.displayValue().endsWith("(\"Hear in Noise\")"))

        val binaryEntry = HandleInspector.fromBytes(30, byteArrayOf(0x01, 0x00, 0x0D, 0x41))
        assertTrue(binaryEntry.isReadable)
        assertNull(binaryEntry.ascii)
        assertEquals("01 00 0D 41", binaryEntry.displayValue())

        val numericAscii = HandleInspector.fromBytes(48, byteArrayOf(0x31, 0x32)) // "12" (no letters)
        assertNull(numericAscii.ascii)
    }

    @Test
    fun blocksSafetyCriticalHandlesFromScanning() {
        assertTrue(Handles.START_DFU in HandleInspector.BLOCKED_HANDLES)
        assertTrue(Handles.START_FITTING_AUTH_WINDOW in HandleInspector.BLOCKED_HANDLES)
        assertTrue(Handles.PUSH_BUTTON in HandleInspector.BLOCKED_HANDLES)
        assertTrue(Handles.AURACAST_CONTROL in HandleInspector.BLOCKED_HANDLES)
        assertFalse(30 in HandleInspector.BLOCKED_HANDLES)
        assertFalse(48 in HandleInspector.BLOCKED_HANDLES)
        assertTrue(HandleInspector.KNOWN_MID_HANDLES.none { it in HandleInspector.BLOCKED_HANDLES })
    }

    @Test
    fun computesByteOffsetsAndCompactRanges() {
        val idx = HandleInspector.changedByteIndices(
            "01 00 00 0D 41 90 48",
            "01 00 FF 0D 42 91 48",
        )
        assertEquals(listOf(2, 4, 5), idx)
        assertEquals("2, 4..5", HandleInspector.formatByteRanges(idx))
        assertEquals("0, 26..29, 45", HandleInspector.formatByteRanges(listOf(45, 27, 26, 29, 28, 0)))
    }

    @Test
    fun diffsReadableSnapshotsAndIgnoresTransientErrors() {
        val baseline = mapOf(
            2 to HandleInspector.fromBytes(2, byteArrayOf(0x01)),
            30 to HandleInspector.fromBytes(30, byteArrayOf(0x01, 0x00, 0xAA.toByte())),
            32 to HandleInspector.fromBytes(32, byteArrayOf(0x00, 0x00)),
            33 to HandleInspector.fromBytes(33, byteArrayOf(0x05)),
            48 to HandleInspector.fromBytes(48, byteArrayOf(0x16)),
            55 to HandleInspector.fromTimeout(55),
        )
        val current = mapOf(
            2 to HandleInspector.fromBytes(2, byteArrayOf(0x00)), // changed
            30 to HandleInspector.fromBytes(30, byteArrayOf(0x01, 0x00, 0xAA.toByte())), // unchanged
            32 to HandleInspector.fromError(32, "0x02"), // transient error -> skipped, not REMOVED
            // 33 absent from current -> REMOVED
            48 to HandleInspector.fromBytes(48, byteArrayOf(0x17)), // changed
            55 to HandleInspector.fromBytes(55, byteArrayOf(0x01)), // timed out in baseline -> skipped, not ADDED
            76 to HandleInspector.fromBytes(76, byteArrayOf(0x04, 0x02)), // absent in baseline -> ADDED
        )

        val diffs = HandleInspector.diff(baseline, current)
        assertEquals(listOf(2, 33, 48, 76), diffs.map { it.handle })
        assertEquals(HandleDiffKind.CHANGED, diffs[0].kind)
        assertEquals(listOf(0), diffs[0].changedByteIndices)
        assertEquals(HandleDiffKind.REMOVED, diffs[1].kind)
        assertEquals(HandleDiffKind.CHANGED, diffs[2].kind)
        assertEquals(HandleDiffKind.ADDED, diffs[3].kind)

        val report = HandleInspector.formatDiff("Right", "Left", diffs)
        assertTrue(report.contains("# Diff: Right -> Left (4 changes)"))
        assertTrue(report.contains("H2 (Hearing instrument side) @[bytes 0]"))
        assertTrue(report.contains("H33 (unknown): - 05"))
        assertTrue(report.contains("H76 (unknown): + 04 02"))
    }
}
