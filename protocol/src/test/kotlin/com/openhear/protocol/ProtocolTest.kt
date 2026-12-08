package com.openhear.protocol

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtocolTest {

    @Test
    fun encoderRoundTripWithMic() {
        val challenge = ByteArray(42) { (it * 7 + 3).toByte() }
        val shared = ByteArray(32) { (0xA0 + it).toByte() }
        val derived = deriveKeys(challenge, secVersion = 2, sharedAppKey = shared).derived

        val tx = Encoder(mic = true).apply { setKeys(derived.hiSession, derived.appSession) }
        val rx = Encoder(mic = true).apply { setKeys(derived.appSession, derived.hiSession) }

        val plain = byteArrayOf(0x04, Handles.ACTIVE_PROGRAM.toByte())
        val cipher = tx.encrypt(plain)
        assertEquals(plain.size + 4, cipher.size)
        assertArrayEquals(plain, rx.decrypt(cipher))

        val plain2 = "APP says hi ".toByteArray()
        assertArrayEquals(plain2, rx.decrypt(tx.encrypt(plain2)))
    }

    @Test(expected = IllegalArgumentException::class)
    fun encoderRejectsTamperedMic() {
        val challenge = ByteArray(42) { it.toByte() }
        val derived = deriveKeys(challenge, secVersion = 2).derived
        val tx = Encoder(mic = true).apply { setKeys(derived.hiSession, derived.appSession) }
        val rx = Encoder(mic = true).apply { setKeys(derived.appSession, derived.hiSession) }
        val cipher = tx.encrypt(byteArrayOf(0x01, 0x02, 0x03))
        cipher[0] = (cipher[0].toInt() xor 0xFF).toByte()
        rx.decrypt(cipher)
    }

    @Test
    fun programMaskNormalAndReversed() {
        assertEquals(listOf(0, 1, 2, 3), Frames.programIndices(byteArrayOf(0x0F, 0x00, 0x00, 0x00)))
        assertEquals(listOf(0, 1, 2, 3), Frames.programIndices(byteArrayOf(0x00, 0x00, 0x00, 0xF0.toByte())))
    }

    @Test
    fun unknownPlatformIsNullAndReadOnly() {
        assertNull(Platform.of(6, 0))
        assertEquals(Platform.V5_1, Platform.of(5, 1))
        assertEquals(Platform.V5_0, Platform.of(5, 0))
        assertFalse(Handles.START_DFU in Platform.V5_1.writable)
        assertFalse(Handles.START_FITTING_AUTH_WINDOW in Platform.V5_1.writable)
        assertTrue(Platform.V5_1.writeAllowed(Handles.MELODY, byteArrayOf(5, 0)))
        assertFalse(Platform.V5_1.writeAllowed(Handles.MELODY, byteArrayOf(1, 0)))
    }

    @Test
    fun gainRecordAndWriteGuard() {
        val base = ByteArray(13).apply {
            this[0] = 0x36
            this[1] = 0x20
            this[5] = 0x77
        }
        val eq = Eq(-5, 4, 6)
        val updated = GainRecord.withEq(base, eq)
        assertEquals(eq, GainRecord.read(updated))
        assertTrue(SoundWriteGuard.gainOk(base, updated))

        val corrupted = updated.copyOf().apply { this[5] = 0x11 }
        assertFalse(SoundWriteGuard.gainOk(base, corrupted))
    }

    @Test
    fun tinnitusEdgeGuardsAndRestore() {
        val fitted = byteArrayOf(21, 26, 37, 38, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte())
        val openLow = Tinnitus.withHighPass(fitted, 0)!!
        assertEquals(0, Tinnitus.highPass(openLow))
        val bothOpenCheck = Tinnitus.withLowPass(openLow, 0)!!
        assertEquals(1, Tinnitus.highPass(bothOpenCheck))

        val withNature = Tinnitus.withNature(fitted, 2, Side.RIGHT)!!
        assertEquals(2, Tinnitus.nature(withNature))
        assertTrue(SoundWriteGuard.featuresOk(fitted, withNature, fitted, Side.RIGHT))
        assertFalse(SoundWriteGuard.featuresOk(fitted, withNature, fitted, Side.LEFT))

        val restored = Tinnitus.restore(withNature, fitted, Side.RIGHT)
        assertArrayEquals(fitted, restored)
    }

    @Test
    fun receiverCheckCrc8V2() {
        val rec = ByteArray(14).apply {
            this[1] = 0x21
            this[2] = 0x01
            this[3] = 0x01 // Medium power
            this[4] = 0x02
            this[5] = 0x03
        }
        rec[0] = ReceiverCheck.crc8(rec, 1, 14).toByte()
        val blob = byteArrayOf(2, 0x07) + rec + rec
        val parsed = ReceiverCheck.parse(blob)
        assertNotNull(parsed)
        assertFalse(parsed!!.error)
        assertEquals("Medium (MP)", parsed.current?.powerLabel)
    }

    @Test
    fun streamVolumeStepsSnapToDefault() {
        val default = 170
        val defaultStep = StreamVolume.step(default)
        assertEquals(9, defaultStep)
        assertEquals(default, StreamVolume.stepped(StreamVolume.attenuationOf(8), +1, default))
        for (s in 1..StreamVolume.STEPS) {
            assertEquals(s, StreamVolume.step(StreamVolume.attenuationOf(s)))
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun buttonEngineDetectsShortDoubleLong() = runTest {
        val got = mutableListOf<ButtonGesture>()
        val engine = ButtonEngine(this, longMs = 400, doubleWindowMs = 1_300) { got += it }

        engine.onPress(0)
        engine.onRelease(100)
        advanceTimeBy(1_400)
        runCurrent()
        assertEquals(listOf(ButtonGesture.SHORT), got)

        engine.onPress(2_000)
        engine.onRelease(2_100)
        engine.onPress(2_600)
        engine.onRelease(2_700)
        advanceTimeBy(1_500)
        runCurrent()
        assertEquals(listOf(ButtonGesture.SHORT, ButtonGesture.DOUBLE), got)

        engine.onPress(5_000)
        engine.onRelease(5_500)
        runCurrent()
        assertEquals(listOf(ButtonGesture.SHORT, ButtonGesture.DOUBLE, ButtonGesture.LONG), got)
    }

    @Test
    fun batteryEstimatorAndProximity() {
        assertEquals(83, BatteryEstimator.resolvePercent(83, 8))
        assertEquals(80, BatteryEstimator.resolvePercent(null, 8))
        val h0 = 1_000_000L
        val samples = listOf(
            BatteryEstimator.Point(h0, 90, false),
            BatteryEstimator.Point(h0 + 3_600_000L * 2, 80, false),
        )
        val est = BatteryEstimator.estimateRemainingHours(samples, 80)
        assertNotNull(est)
        assertEquals(16f, est!!, 0.2f)

        assertEquals(ProximityMath.Trend.CLOSER, ProximityMath.trend(listOf(-82, -80, -70, -66)))
        assertEquals(ProximityMath.Trend.FARTHER, ProximityMath.trend(listOf(-55, -58, -72, -76)))
    }

    @Test
    fun proDspImpulseAndUnbundledFocusOnRealSlices() {
        // P1: NR=16, Impulse=9, TsgLP=37, TsgHP=26, TsgNat=43, Wind=52, Band=3, TsgMod=21, Dir=7
        val p1 = Crypto.hex("10 09 25 1A 2B 34 03 15 07")
        assertEquals(SoundEnhancer.Position.IMPULSE_MILD, SoundEnhancer.selected(SoundEnhancer.Control.IMPULSE, p1))
        val p1StrongImp = SoundEnhancer.apply(p1, SoundEnhancer.Position.IMPULSE_STRONG)
        assertTrue(SoundWriteGuard.featuresOk(p1, p1StrongImp, p1))
        assertEquals(SoundEnhancer.Position.IMPULSE_STRONG, SoundEnhancer.selected(SoundEnhancer.Control.IMPULSE, p1StrongImp))

        val p1FineNr = SoundEnhancer.apply(p1, SoundEnhancer.Position.NOISE_VERY_MILD)
        assertTrue(SoundWriteGuard.featuresOk(p1, p1FineNr, p1))
        assertEquals(SoundEnhancer.Position.NOISE_VERY_MILD, SoundEnhancer.selected(SoundEnhancer.Control.NOISE, p1FineNr, proMode = true))

        // P2 beamformer (mode 38): Impulse=8, Band=0, DNR=57 (no directionality slot)
        val p2 = Crypto.hex("08 25 1A 2B 33 00 15 39 FF")
        assertEquals(4, SoundEnhancer.positions(SoundEnhancer.Control.SPEECH_BAND, p2, 38, proMode = true).size)
        val p2DnrOff = SoundEnhancer.apply(p2, SoundEnhancer.Position.DNR_OFF)
        assertFalse(SoundWriteGuard.featuresOk(p2, p2DnrOff, p2, allowDnrOff = false))
        assertTrue(SoundWriteGuard.featuresOk(p2, p2DnrOff, p2, allowDnrOff = true))
    }

    @Test
    fun proGainRecordCrossoverAndBandsGuard() {
        val base = Crypto.hex("36 00 00 00 00 00 00 00 00 00 00 00 00")
        val bands = listOf(-3, -2, -1, 0, 1, 2, 3, 2, 1, 0)
        val pro = GainRecord.withPro(base, eq = Eq(1, 2, -1), crossoverLow = 2, crossoverHigh = 5, bands = bands)
        assertEquals(2 to 5, GainRecord.readCrossover(pro))
        assertEquals(bands, GainRecord.readBands(pro))
        assertEquals(Eq(1, 2, -1), GainRecord.read(pro))
        assertFalse(SoundWriteGuard.gainOk(base, pro))
        assertTrue(SoundWriteGuard.gainOkPro(base, pro))
    }
}
