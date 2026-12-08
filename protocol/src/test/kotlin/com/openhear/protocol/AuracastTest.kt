package com.openhear.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AuracastTest {

    private fun ad(type: Int, vararg payload: Int): ByteArray =
        byteArrayOf((payload.size + 1).toByte(), type.toByte()) + payload.map { it.toByte() }.toByteArray()

    private fun ltv(type: Int, bytes: ByteArray): ByteArray =
        byteArrayOf((bytes.size + 1).toByte(), type.toByte()) + bytes

    @Test
    fun parsesExtendedBroadcastAndPublicMetadata() {
        val programInfo = ltv(0x03, "Gate B12 Boarding".toByteArray(Charsets.UTF_8))
        val lang = ltv(0x04, "eng".toByteArray(Charsets.US_ASCII))
        val ctx = ltv(0x02, byteArrayOf(0x40, 0x00)) // Live
        val meta = programInfo + lang + ctx

        // 0x1852 Broadcast Audio Announcement: Broadcast ID = 0x1A2B3C (LE: 3C 2B 1A)
        val baa = ad(0x16, 0x52, 0x18, 0x3C, 0x2B, 0x1A)
        // 0x1856 Public Broadcast Announcement: features = 0x05 (encrypted + HQ), metaLen, meta
        val pbaPayload = byteArrayOf(0x56, 0x18, 0x05, meta.size.toByte()) + meta
        val pba = byteArrayOf((pbaPayload.size + 1).toByte(), 0x16) + pbaPayload
        // 0x30 Broadcast Name
        val nameBytes = "Airport Audio".toByteArray(Charsets.UTF_8)
        val bn = byteArrayOf((nameBytes.size + 1).toByte(), 0x30) + nameBytes

        val parsed = Auracast.parseAdvertisement(baa + pba + bn)
        assertTrue(parsed.isAuracast)
        assertTrue(parsed.isPublicBroadcast)
        assertEquals(0x1A2B3C, parsed.broadcastId)
        assertEquals("Airport Audio", parsed.displayName)
        assertTrue(parsed.encrypted)
        assertFalse(parsed.standardQuality)
        assertTrue(parsed.highQuality)
        assertEquals(2, parsed.uriQualityMask)
        assertEquals("HQ 48 kHz", parsed.qualityLabel)
        assertEquals("Gate B12 Boarding", parsed.metadata.programInfo)
        assertEquals("eng", parsed.metadata.language)
        assertEquals(listOf("Live"), parsed.metadata.contextLabels)
    }

    @Test
    fun ignoresNonAuracastAdvertisements() {
        val plain = ad(0x09, 'F'.code, 'o'.code, 'o'.code)
        val parsed = Auracast.parseAdvertisement(plain)
        assertFalse(parsed.isAuracast)
        assertNull(parsed.broadcastId)
        assertEquals("Foo", parsed.localName)
    }

    @Test
    fun parsesBassReceiveStateIncludingBadCodeOffset() {
        // Empty = idle
        assertNull(Auracast.parseReceiveState(byteArrayOf()))

        val meta = ltv(0x03, "ESPN HD".toByteArray()) + ltv(0x04, "eng".toByteArray())
        val synced = byteArrayOf(
            0x01, // sourceId
            0x01, // random address
            0x66, 0x55, 0x44, 0x33, 0x22, 0x11, // LSB-first -> 11:22:33:44:55:66
            0x02, // advSid
            0xEF.toByte(), 0xCD.toByte(), 0xAB.toByte(), // broadcastId = 0xABCDEF
            0x02, // PA synced
            0x02, // decrypting
            0x01, // 1 subgroup
            0x03, 0x00, 0x00, 0x00, // BIS channels 1 & 2 active
            meta.size.toByte(),
        ) + meta

        val st = Auracast.parseReceiveState(synced)
        assertNotNull(st)
        st!!
        assertEquals("11:22:33:44:55:66", st.sourceAddress)
        assertEquals("ABCDEF", st.broadcastIdHex)
        assertEquals(Auracast.PaSyncState.SYNCED, st.paSync)
        assertEquals(Auracast.BigEncryption.DECRYPTING, st.encryption)
        assertTrue(st.isReceivingAudio)
        assertEquals(2, st.totalActiveChannels)
        assertEquals("ESPN HD", st.programInfo)
        assertEquals("eng", st.language)

        // BAD_CODE inserts 16 bytes before numSubgroups
        val badCode = byteArrayOf(
            0x01, 0x00, 0x01, 0x02, 0x03, 0x04, 0x05, 0x06,
            0x00, 0x10, 0x20, 0x30,
            0x02, 0x03, // PA synced, BAD_CODE
        ) + ByteArray(16) { 0x41 } + byteArrayOf(0x01, 0x00, 0x00, 0x00, 0x00, 0x00)
        val bad = Auracast.parseReceiveState(badCode)!!
        assertEquals(Auracast.BigEncryption.BAD_CODE, bad.encryption)
        assertFalse(bad.isReceivingAudio)
        assertEquals(1, bad.subgroups.size)
    }

    @Test
    fun roundTripsBluetoothBroadcastUri() {
        val uri = Auracast.buildBroadcastUri(
            broadcastId = 0x1A2B3C,
            address = "a1:b2:c3:d4:e5:f6",
            addressType = 1,
            broadcastName = "Gym TV 4",
            advertisingSid = 3,
            broadcastCode = "secret123",
            qualityMask = 2,
            paInterval = 0x0030,
        )
        assertTrue(uri.startsWith("BLUETOOTH:UUID:184F;"))
        assertTrue(uri.endsWith(";;"))

        val parsed = Auracast.parseBroadcastUri(uri)
        assertNotNull(parsed)
        parsed!!
        assertEquals("Gym TV 4", parsed.broadcastName)
        assertEquals(1, parsed.addressType)
        assertEquals("A1:B2:C3:D4:E5:F6", parsed.address)
        assertEquals(3, parsed.advertisingSid)
        assertEquals(0x1A2B3C, parsed.broadcastId)
        assertEquals("secret123", parsed.broadcastCode)
        assertEquals(2, parsed.qualityMask)
        assertEquals(0x0030, parsed.paInterval)
    }
}
