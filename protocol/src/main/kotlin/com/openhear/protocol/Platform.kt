package com.openhear.protocol

/**
 * GN handle-protocol generations chosen from the GN Version characteristic.
 * Unknown protocol generations stay strictly read-only so firmware, DFU, and
 * fitting handles can never be written accidentally.
 *
 * Adapted from I-Hear-You (MIT License).
 */
enum class Platform(
    val label: String,
    val pushButton: Int?,
    val startDfu: Int,
    val hiState: Int?,
    val tapConfig: Int?,
    val standardFeatures: Boolean,
) {
    V1("GN Protocol 1", pushButton = null, startDfu = 53, hiState = null, tapConfig = null, standardFeatures = false),
    V2("GN Protocol 2", pushButton = 57, startDfu = 53, hiState = 54, tapConfig = null, standardFeatures = false),
    V3("GN Protocol 3", pushButton = 57, startDfu = 53, hiState = 54, tapConfig = null, standardFeatures = false),
    V4("GN Protocol 4", pushButton = 53, startDfu = 49, hiState = 50, tapConfig = null, standardFeatures = true),
    V5_0("GN Protocol 5.0", pushButton = 53, startDfu = 49, hiState = 50, tapConfig = 66, standardFeatures = true),
    V5_1("GN Protocol 5.1", pushButton = 53, startDfu = 49, hiState = 50, tapConfig = 66, standardFeatures = true),
    ;

    val programSound: Boolean get() = this == V4 || this == V5_0 || this == V5_1
    val streamVolume: Boolean get() = programSound
    val streamType: Int? get() = if (this == V1) null else Handles.STREAM_TYPE
    val receiverCheck: Int? get() = if (programSound) Handles.RIE_DETECT else null
    val melodySize: Int get() = if (this == V1 || this == V2) 1 else 2
    val criticalAlgoLength: Int get() = if (this == V5_0 || this == V5_1) 8 else 22

    val writable: Set<Int>
        get() = setOfNotNull(
            Handles.MIC_ATTENUATION,
            Handles.ACTIVE_PROGRAM,
            Handles.PROGRAM_NAME_SELECTOR,
            tapConfig,
            Handles.GAIN_DATA.takeIf { programSound },
            Handles.STANDARD_FEATURES.takeIf { programSound },
            Handles.STREAMER_ATTENUATION.takeIf { streamVolume },
            Handles.MELODY.takeIf { streamVolume },
        )

    fun writeAllowed(handle: Int, data: ByteArray): Boolean {
        if (handle !in writable) return false
        return when (handle) {
            Handles.MELODY -> Melody.allowed(this, data)
            Handles.STREAMER_ATTENUATION -> data.size == 2
            else -> true
        }
    }

    companion object {
        fun of(protocolVersion: Int, handleListVersion: Int): Platform? = when (protocolVersion) {
            1 -> V1
            2 -> V2
            3 -> V3
            4 -> V4
            5 -> if (handleListVersion != 0) V5_1 else V5_0
            else -> null
        }
    }
}
