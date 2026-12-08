package com.openhear.protocol

import java.util.Base64
import java.util.UUID

/**
 * Pure-JVM Bluetooth SIG Auracast / LE Audio Broadcast parsers and URI builder:
 *  - Broadcast Audio Announcement (`0x1852`): 24-bit Broadcast ID
 *  - Public Broadcast Announcement (`0x1856`): encryption, SQ/HQ quality flags, LTV metadata
 *  - Broadcast Name (AD type `0x30`)
 *  - Broadcast Audio Scan Service (`0x184F` / `0x2BC8`): live Broadcast Receive State
 *  - Broadcast Audio URI (`BLUETOOTH:UUID:184F;...;;`) for native Android `BassClientService` join
 */
object Auracast {

    val BASS_SERVICE: UUID = UUID.fromString("0000184f-0000-1000-8000-00805f9b34fb")
    val BASS_RECEIVE_STATE: UUID = UUID.fromString("00002bc8-0000-1000-8000-00805f9b34fb")

    const val UUID_16_BROADCAST_AUDIO = 0x1852
    const val UUID_16_PUBLIC_BROADCAST = 0x1856

    private const val AD_TYPE_SHORT_NAME = 0x08
    private const val AD_TYPE_COMPLETE_NAME = 0x09
    private const val AD_TYPE_SERVICE_DATA_16 = 0x16
    private const val AD_TYPE_BROADCAST_NAME = 0x30

    private const val LTV_PREFERRED_CONTEXT = 0x01
    private const val LTV_STREAMING_CONTEXT = 0x02
    private const val LTV_PROGRAM_INFO = 0x03
    private const val LTV_LANGUAGE = 0x04
    private const val LTV_PARENTAL_RATING = 0x06
    private const val LTV_PROGRAM_INFO_URI = 0x07
    private const val LTV_IMMEDIATE_RENDER = 0x0A

    data class LtvMetadata(
        val programInfo: String? = null,
        val language: String? = null,
        val streamingContextMask: Int = 0,
        val preferredContextMask: Int = 0,
        val parentalRating: Int? = null,
        val programInfoUri: String? = null,
        val immediateRendering: Boolean = false,
    ) {
        val contextLabels: List<String>
            get() = decodeContextMask(if (streamingContextMask != 0) streamingContextMask else preferredContextMask)
    }

    data class ParsedAnnouncement(
        val broadcastId: Int?,
        val broadcastName: String?,
        val localName: String?,
        val publicBroadcastFeatures: Int?,
        val metadata: LtvMetadata = LtvMetadata(),
        val rawPublicMetadata: ByteArray? = null,
    ) {
        val isAuracast: Boolean get() = broadcastId != null
        val isPublicBroadcast: Boolean get() = publicBroadcastFeatures != null
        val encrypted: Boolean get() = (publicBroadcastFeatures ?: 0) and 0x01 != 0
        val standardQuality: Boolean get() = (publicBroadcastFeatures ?: 0) and 0x02 != 0
        val highQuality: Boolean get() = (publicBroadcastFeatures ?: 0) and 0x04 != 0

        /** Quality bitfield for Bluetooth SIG Broadcast Audio URI `SQ:` key (1=SQ, 2=HQ, 3=both). */
        val uriQualityMask: Int
            get() = ((if (standardQuality) 1 else 0) or (if (highQuality) 2 else 0))

        val displayName: String
            get() = broadcastName?.takeIf { it.isNotBlank() }
                ?: localName?.takeIf { it.isNotBlank() }
                ?: metadata.programInfo?.takeIf { it.isNotBlank() }
                ?: broadcastId?.let { "Broadcast ${formatBroadcastId(it)}" }
                ?: "Auracast Broadcast"

        val qualityLabel: String?
            get() = when {
                highQuality && standardQuality -> "HQ + SQ"
                highQuality -> "HQ 48 kHz"
                standardQuality -> "SQ"
                isPublicBroadcast -> "Public"
                else -> null
            }

        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is ParsedAnnouncement) return false
            return broadcastId == other.broadcastId &&
                broadcastName == other.broadcastName &&
                localName == other.localName &&
                publicBroadcastFeatures == other.publicBroadcastFeatures &&
                metadata == other.metadata &&
                (rawPublicMetadata?.contentEquals(other.rawPublicMetadata) ?: (other.rawPublicMetadata == null))
        }

        override fun hashCode(): Int {
            var h = broadcastId ?: 0
            h = 31 * h + (broadcastName?.hashCode() ?: 0)
            h = 31 * h + (localName?.hashCode() ?: 0)
            h = 31 * h + (publicBroadcastFeatures ?: 0)
            h = 31 * h + metadata.hashCode()
            h = 31 * h + (rawPublicMetadata?.contentHashCode() ?: 0)
            return h
        }
    }

    enum class PaSyncState(val code: Int, val label: String) {
        NOT_SYNCED(0, "Not synced"),
        SYNC_INFO_REQUEST(1, "Sync requested"),
        SYNCED(2, "Synced"),
        FAILED(3, "Sync failed"),
        NO_PAST(4, "No PAST"),
        UNKNOWN(-1, "Unknown");

        companion object {
            fun of(code: Int): PaSyncState = entries.firstOrNull { it.code == code } ?: UNKNOWN
        }
    }

    enum class BigEncryption(val code: Int, val label: String) {
        NOT_ENCRYPTED(0, "Open"),
        BROADCAST_CODE_REQUIRED(1, "Needs code"),
        DECRYPTING(2, "Decrypting"),
        BAD_CODE(3, "Wrong code"),
        UNKNOWN(-1, "Unknown");

        companion object {
            fun of(code: Int): BigEncryption = entries.firstOrNull { it.code == code } ?: UNKNOWN
        }
    }

    data class SubgroupState(
        val bisSyncMask: Long,
        val metadata: LtvMetadata,
    ) {
        val failedToSync: Boolean get() = bisSyncMask == 0xFFFF_FFFFL
        val activeChannels: Int get() = if (failedToSync) 0 else java.lang.Long.bitCount(bisSyncMask)
    }

    data class ReceiveState(
        val sourceId: Int,
        val sourceAddressType: Int,
        val sourceAddress: String,
        val sourceAdvSid: Int,
        val broadcastId: Int,
        val paSync: PaSyncState,
        val encryption: BigEncryption,
        val subgroups: List<SubgroupState>,
    ) {
        val broadcastIdHex: String get() = formatBroadcastId(broadcastId)
        val totalActiveChannels: Int get() = subgroups.sumOf { it.activeChannels }
        val isReceivingAudio: Boolean get() = paSync == PaSyncState.SYNCED && totalActiveChannels > 0
        val programInfo: String? get() = subgroups.firstNotNullOfOrNull { it.metadata.programInfo }
        val language: String? get() = subgroups.firstNotNullOfOrNull { it.metadata.language }
    }

    data class ParsedUri(
        val raw: String,
        val broadcastName: String? = null,
        val addressType: Int? = null,
        val address: String? = null,
        val advertisingSid: Int? = null,
        val broadcastId: Int? = null,
        val broadcastCode: String? = null,
        val qualityMask: Int? = null,
        val paInterval: Int? = null,
    ) {
        val displayName: String
            get() = broadcastName?.takeIf { it.isNotBlank() }
                ?: broadcastId?.let { "Broadcast ${formatBroadcastId(it)}" }
                ?: address
                ?: "Auracast URI"
    }

    fun formatBroadcastId(id: Int): String = "%06X".format(id and 0xFF_FFFF)

    /** Walks raw BLE Legacy or Extended Advertising AD records (`[len][type][data...]`). */
    fun parseAdvertisement(raw: ByteArray?): ParsedAnnouncement {
        if (raw == null || raw.isEmpty()) {
            return ParsedAnnouncement(null, null, null, null)
        }
        var broadcastId: Int? = null
        var broadcastName: String? = null
        var localName: String? = null
        var pbpFeatures: Int? = null
        var pbpMeta = LtvMetadata()
        var pbpMetaRaw: ByteArray? = null

        var i = 0
        while (i < raw.size) {
            val len = raw[i].toInt() and 0xff
            if (len == 0) break
            val end = i + 1 + len
            if (end > raw.size) break
            val type = raw[i + 1].toInt() and 0xff
            val dataStart = i + 2
            val dataLen = len - 1
            if (dataLen > 0) {
                when (type) {
                    AD_TYPE_BROADCAST_NAME -> {
                        val s = String(raw, dataStart, dataLen, Charsets.UTF_8).trim('\u0000', ' ')
                        if (s.isNotEmpty()) broadcastName = s
                    }
                    AD_TYPE_COMPLETE_NAME -> {
                        val s = String(raw, dataStart, dataLen, Charsets.UTF_8).trim('\u0000', ' ')
                        if (s.isNotEmpty()) localName = s
                    }
                    AD_TYPE_SHORT_NAME -> if (localName == null) {
                        val s = String(raw, dataStart, dataLen, Charsets.UTF_8).trim('\u0000', ' ')
                        if (s.isNotEmpty()) localName = s
                    }
                    AD_TYPE_SERVICE_DATA_16 -> if (dataLen >= 2) {
                        val uuid16 = (raw[dataStart].toInt() and 0xff) or
                            ((raw[dataStart + 1].toInt() and 0xff) shl 8)
                        val pStart = dataStart + 2
                        val pLen = dataLen - 2
                        when (uuid16) {
                            UUID_16_BROADCAST_AUDIO -> if (pLen >= 3) {
                                broadcastId = (raw[pStart].toInt() and 0xff) or
                                    ((raw[pStart + 1].toInt() and 0xff) shl 8) or
                                    ((raw[pStart + 2].toInt() and 0xff) shl 16)
                            }
                            UUID_16_PUBLIC_BROADCAST -> if (pLen >= 2) {
                                pbpFeatures = raw[pStart].toInt() and 0xff
                                val metaLen = raw[pStart + 1].toInt() and 0xff
                                val available = (pLen - 2).coerceAtLeast(0)
                                val actualLen = metaLen.coerceAtMost(available)
                                if (actualLen > 0) {
                                    val slice = raw.copyOfRange(pStart + 2, pStart + 2 + actualLen)
                                    pbpMetaRaw = slice
                                    pbpMeta = parseLtvMetadata(slice)
                                }
                            }
                        }
                    }
                }
            }
            i = end
        }
        return ParsedAnnouncement(
            broadcastId = broadcastId,
            broadcastName = broadcastName,
            localName = localName,
            publicBroadcastFeatures = pbpFeatures,
            metadata = pbpMeta,
            rawPublicMetadata = pbpMetaRaw,
        )
    }

    /** Decodes Bluetooth SIG Generic Audio LTV (Length-Type-Value) metadata structures. */
    fun parseLtvMetadata(bytes: ByteArray?): LtvMetadata {
        if (bytes == null || bytes.isEmpty()) return LtvMetadata()
        var programInfo: String? = null
        var language: String? = null
        var streamingCtx = 0
        var preferredCtx = 0
        var parental: Int? = null
        var programUri: String? = null
        var immediate = false

        var i = 0
        while (i < bytes.size) {
            val len = bytes[i].toInt() and 0xff
            if (len == 0) break
            val end = i + 1 + len
            if (end > bytes.size) break
            val type = bytes[i + 1].toInt() and 0xff
            val vStart = i + 2
            val vLen = len - 1
            when (type) {
                LTV_PREFERRED_CONTEXT -> if (vLen >= 2) {
                    preferredCtx = (bytes[vStart].toInt() and 0xff) or ((bytes[vStart + 1].toInt() and 0xff) shl 8)
                }
                LTV_STREAMING_CONTEXT -> if (vLen >= 2) {
                    streamingCtx = (bytes[vStart].toInt() and 0xff) or ((bytes[vStart + 1].toInt() and 0xff) shl 8)
                }
                LTV_PROGRAM_INFO -> if (vLen > 0) {
                    val s = String(bytes, vStart, vLen, Charsets.UTF_8).trim('\u0000', ' ')
                    if (s.isNotEmpty()) programInfo = s
                }
                LTV_LANGUAGE -> if (vLen == 3) {
                    val s = String(bytes, vStart, 3, Charsets.US_ASCII).trim('\u0000', ' ')
                    if (s.all { it.isLetter() }) language = s.lowercase()
                }
                LTV_PARENTAL_RATING -> if (vLen >= 1) {
                    parental = bytes[vStart].toInt() and 0xff
                }
                LTV_PROGRAM_INFO_URI -> if (vLen > 0) {
                    val s = String(bytes, vStart, vLen, Charsets.UTF_8).trim('\u0000', ' ')
                    if (s.isNotEmpty()) programUri = s
                }
                LTV_IMMEDIATE_RENDER -> immediate = true
            }
            i = end
        }
        return LtvMetadata(
            programInfo = programInfo,
            language = language,
            streamingContextMask = streamingCtx,
            preferredContextMask = preferredCtx,
            parentalRating = parental,
            programInfoUri = programUri,
            immediateRendering = immediate,
        )
    }

    /** Decodes a Bluetooth SIG BASS (`0x184F`) Broadcast Receive State (`0x2BC8`) value. Empty = idle slot. */
    fun parseReceiveState(bytes: ByteArray?): ReceiveState? {
        if (bytes == null || bytes.size < 15) return null
        val sourceId = bytes[0].toInt() and 0xff
        val addrType = bytes[1].toInt() and 0xff
        val addr = (7 downTo 2).joinToString(":") { "%02X".format(bytes[it].toInt() and 0xff) }
        val sid = bytes[8].toInt() and 0xff
        val broadcastId = (bytes[9].toInt() and 0xff) or
            ((bytes[10].toInt() and 0xff) shl 8) or
            ((bytes[11].toInt() and 0xff) shl 16)
        val paSync = PaSyncState.of(bytes[12].toInt() and 0xff)
        val enc = BigEncryption.of(bytes[13].toInt() and 0xff)
        var pos = 14
        if (enc == BigEncryption.BAD_CODE) {
            pos += 16 // skip 16-byte Bad_Code field
            if (pos >= bytes.size) return null
        }
        val numSubgroups = bytes[pos++].toInt() and 0xff
        val subgroups = ArrayList<SubgroupState>(numSubgroups.coerceAtMost(8))
        repeat(numSubgroups) {
            if (pos + 5 > bytes.size) return@repeat
            val bis = (bytes[pos].toLong() and 0xff) or
                ((bytes[pos + 1].toLong() and 0xff) shl 8) or
                ((bytes[pos + 2].toLong() and 0xff) shl 16) or
                ((bytes[pos + 3].toLong() and 0xff) shl 24)
            pos += 4
            val metaLen = bytes[pos++].toInt() and 0xff
            val metaEnd = (pos + metaLen).coerceAtMost(bytes.size)
            val meta = if (metaEnd > pos) parseLtvMetadata(bytes.copyOfRange(pos, metaEnd)) else LtvMetadata()
            pos = metaEnd
            subgroups += SubgroupState(bisSyncMask = bis, metadata = meta)
        }
        return ReceiveState(
            sourceId = sourceId,
            sourceAddressType = addrType,
            sourceAddress = addr,
            sourceAdvSid = sid,
            broadcastId = broadcastId,
            paSync = paSync,
            encryption = enc,
            subgroups = subgroups,
        )
    }

    /**
     * Builds an official Bluetooth SIG Broadcast Audio URI (`BLUETOOTH:UUID:184F;...;;`)
     * accepted by Android's `AudioStreamConfirmDialogActivity` (`ACTION_VIEW`).
     */
    fun buildBroadcastUri(
        broadcastId: Int,
        address: String,
        addressType: Int = 1,
        broadcastName: String? = null,
        advertisingSid: Int? = null,
        broadcastCode: String? = null,
        qualityMask: Int = 0,
        paInterval: Int? = null,
        rawPublicMetadata: ByteArray? = null,
    ): String {
        val b64 = Base64.getEncoder()
        val parts = ArrayList<String>(10)
        parts += "UUID:184F"
        broadcastName?.trim()?.takeIf { it.isNotEmpty() }?.let {
            parts += "BN:${b64.encodeToString(it.toByteArray(Charsets.UTF_8))}"
        }
        if (qualityMask in 1..3) {
            parts += "SQ:%X".format(qualityMask)
        }
        parts += "AT:${if (addressType == 0) 0 else 1}"
        val cleanMac = address.replace(":", "").replace("-", "").uppercase()
        if (cleanMac.length == 12 && cleanMac.all { it in '0'..'9' || it in 'A'..'F' }) {
            parts += "AD:$cleanMac"
        }
        if (advertisingSid != null && advertisingSid in 0..15) {
            parts += "AS:%X".format(advertisingSid)
        }
        parts += "BI:${formatBroadcastId(broadcastId)}"
        if (paInterval != null && paInterval in 6..0xFFFF) {
            parts += "PI:%04X".format(paInterval)
        }
        broadcastCode?.takeIf { it.isNotEmpty() }?.let { code ->
            parts += "BC:${b64.encodeToString(code.toByteArray(Charsets.UTF_8))}"
        }
        if (rawPublicMetadata != null && rawPublicMetadata.isNotEmpty()) {
            parts += "MD:${b64.encodeToString(rawPublicMetadata)}"
        }
        return "BLUETOOTH:${parts.joinToString(";")};;"
    }

    /** Parses a pasted/QR `BLUETOOTH:UUID:184F;...;;` Broadcast Audio URI. Returns null if malformed. */
    fun parseBroadcastUri(input: String?): ParsedUri? {
        val trimmed = input?.trim() ?: return null
        if (!trimmed.startsWith("BLUETOOTH:", ignoreCase = true)) return null
        val body = trimmed.substringAfter(':').removeSuffix(";;").removeSuffix(";")
        val map = LinkedHashMap<String, String>()
        for (token in body.split(';')) {
            val sep = token.indexOf(':')
            if (sep <= 0) continue
            val key = token.substring(0, sep).trim().uppercase()
            val value = token.substring(sep + 1).trim()
            if (key.isNotEmpty() && value.isNotEmpty()) map[key] = value
        }
        val uuid = map["UUID"]?.uppercase()
        if (uuid != null && uuid != "184F") return null
        val dec = Base64.getDecoder()
        fun decodeB64(s: String?): String? = s?.let {
            runCatching { String(dec.decode(it), Charsets.UTF_8).trim('\u0000') }.getOrNull()
        }
        val adClean = map["AD"]?.replace(":", "")?.uppercase()
            ?.takeIf { it.length == 12 && it.all { c -> c in '0'..'9' || c in 'A'..'F' } }
        val adFormatted = adClean?.chunked(2)?.joinToString(":")
        val bi = map["BI"]?.toIntOrNull(16)?.takeIf { it in 0..0xFF_FFFF }
        if (bi == null && adFormatted == null) return null
        return ParsedUri(
            raw = if (trimmed.endsWith(";;")) trimmed else "$trimmed;;",
            broadcastName = decodeB64(map["BN"]),
            addressType = map["AT"]?.toIntOrNull(),
            address = adFormatted,
            advertisingSid = map["AS"]?.toIntOrNull(16),
            broadcastId = bi,
            broadcastCode = decodeB64(map["BC"]),
            qualityMask = map["SQ"]?.toIntOrNull(16),
            paInterval = map["PI"]?.toIntOrNull(16),
        )
    }

    private fun decodeContextMask(mask: Int): List<String> {
        if (mask == 0) return emptyList()
        val labels = ArrayList<String>()
        val defs = listOf(
            0x0002 to "Conversational",
            0x0004 to "Media",
            0x0008 to "Game",
            0x0010 to "Instructional",
            0x0020 to "Voice Assist",
            0x0040 to "Live",
            0x0080 to "Sound FX",
            0x0100 to "Notifications",
            0x0200 to "Ringtone",
            0x0400 to "Alerts",
            0x0800 to "Emergency",
        )
        for ((bit, label) in defs) {
            if (mask and bit != 0) labels += label
        }
        return labels
    }
}
