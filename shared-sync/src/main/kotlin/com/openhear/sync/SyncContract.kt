package com.openhear.sync

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

object SyncPaths {
    const val STATE_ITEM = "/openhear/state"
    const val STATE_KEY = "snapshot_json"
    const val CMD_MESSAGE = "/openhear/cmd"
    const val REQUEST_STATE = "/openhear/request_state"
    const val PING = "/openhear/ping"
    const val PONG = "/openhear/pong"
    const val RSSI_MESSAGE = "/openhear/rssi"
}

val OpenHearJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    isLenient = true
}

@Serializable
data class AidSyncState(
    val address: String,
    val side: String, // "LEFT" | "RIGHT" | "UNKNOWN"
    val linked: Boolean = false,
    val phase: String = "CONNECTING",
    val batteryPercent: Int? = null,
    val batteryCoarse: Int? = null,
    val batteryExact: Boolean = false,
    val charging: Boolean = false,
    val inCharger: Boolean = false,
    val batteryFull: Boolean = false,
    val estimatedHoursLeft: Float? = null,
    val volumeRaw: Int? = null,
    val volumeStep: Int? = null,
    val startStep: Int? = null,
    val muted: Boolean = false,
    val rssi: Int? = null,
    val model: String? = null,
    val firmware: String? = null,
    val protocolLabel: String? = null,
    val readOnly: Boolean = false,
    val cros: Boolean = false,
    val receiverError: Boolean = false,
    val receiverSummary: String? = null,
    val lastSeenMs: Long? = null,
)

@Serializable
data class ProgramSyncItem(
    val index: Int,
    val name: String,
    val iconKey: String = "all_around",
    val isTinnitus: Boolean = false,
)

@Serializable
data class FavoriteSyncItem(
    val id: String,
    val name: String,
    val iconKey: String = "star",
    val programName: String? = null,
    val colorIndex: Int = 0,
    val colorArgb: Long = 0xFF26D0CEL,
    val pinned: Boolean = false,
)

@Serializable
data class EnhancerSyncControl(
    val control: String, // NOISE | DNR | FOCUS | WIND
    val label: String,
    val selectedPosition: String?,
    val selectedLabel: String?,
    val positions: List<EnhancerSyncOption> = emptyList(),
)

@Serializable
data class EnhancerSyncOption(
    val name: String,
    val label: String,
)

@Serializable
data class TinnitusSyncState(
    val showVariation: Boolean = false,
    val variation: Int? = null,
    val showNature: Boolean = false,
    val nature: Int? = null,
    val showRange: Boolean = false,
    val highPass: Int? = null,
    val lowPass: Int? = null,
    val levelStep: Int? = null,
    val muted: Boolean = false,
)

@Serializable
data class SoundSyncState(
    val program: Int,
    val bass: Int = 0,
    val middle: Int = 0,
    val treble: Int = 0,
    val presets: List<String> = emptyList(),
    val activePreset: String? = null,
    val canReset: Boolean = false,
    val busy: Boolean = false,
    val mixInButtons: List<String> = emptyList(),
    val activeMixIn: String? = null,
    val enhancer: List<EnhancerSyncControl> = emptyList(),
    val tinnitus: TinnitusSyncState? = null,
)

@Serializable
data class WearStateSnapshot(
    val left: AidSyncState? = null,
    val right: AidSyncState? = null,
    val connectedCount: Int = 0,
    val linkedVolume: Boolean = true,
    val volumeStep: Int = 9,
    val startStep: Int? = 9,
    val allMuted: Boolean = false,
    val activeProgramIndex: Int? = null,
    val activeProgramName: String = "All-Around",
    val programs: List<ProgramSyncItem> = emptyList(),
    val favorites: List<FavoriteSyncItem> = emptyList(),
    val activeSceneId: String? = null,
    val activeSceneName: String? = null,
    val activeSceneIconKey: String? = null,
    val activeSceneColorIndex: Int = 0,
    val activeSceneColorArgb: Long? = null,
    val quickSceneIds: List<String> = emptyList(),
    val sound: SoundSyncState? = null,
    val streamLabel: String? = null,
    val showStreamVolume: Boolean = false,
    val streamStep: Int? = null,
    val streamMuted: Boolean = false,
    val surroundingsMode: Boolean = false,
    val takenOver: Boolean = false,
    val demoMode: Boolean = false,
    val liveListenActive: Boolean = false,
    val mediaRoutingToAids: Boolean = true,
    val callRoutingToAids: Boolean = true,
    val routingControlAvailable: Boolean = false,
    val updatedAtMs: Long = 0L,
) {
    fun encode(): String = OpenHearJson.encodeToString(serializer(), this)

    /** Ordered favorite scenes selected for the Live Update pill & watch face complication. */
    fun quickScenes(): List<FavoriteSyncItem> {
        if (favorites.isEmpty()) return emptyList()
        val chosen = quickSceneIds.mapNotNull { id -> favorites.firstOrNull { it.id == id } }
        if (chosen.isNotEmpty()) return chosen
        val pinned = favorites.filter { it.pinned }
        return pinned.ifEmpty { favorites }
    }

    fun activeScene(): FavoriteSyncItem? =
        activeSceneId?.let { id -> favorites.firstOrNull { it.id == id } }

    companion object {
        fun decode(raw: String): WearStateSnapshot? =
            runCatching { OpenHearJson.decodeFromString(serializer(), raw) }.getOrNull()

        fun sampleDemo(): WearStateSnapshot = WearStateSnapshot(
            left = AidSyncState(
                address = "DEMO:00:00:00:22:BD",
                side = "LEFT",
                linked = true,
                phase = "LINKED",
                batteryPercent = 84,
                batteryCoarse = 8,
                batteryExact = true,
                estimatedHoursLeft = 18.5f,
                volumeRaw = 170,
                volumeStep = 9,
                startStep = 9,
                rssi = -56,
                model = "ReSound Vivia 9 (Demo)",
                firmware = "4.12.0",
                protocolLabel = "GN Protocol 5.1",
            ),
            right = AidSyncState(
                address = "DEMO:00:00:00:EE:07",
                side = "RIGHT",
                linked = true,
                phase = "LINKED",
                batteryPercent = 79,
                batteryCoarse = 8,
                batteryExact = true,
                estimatedHoursLeft = 17.2f,
                volumeRaw = 170,
                volumeStep = 9,
                startStep = 9,
                rssi = -52,
                model = "ReSound Vivia 9 (Demo)",
                firmware = "4.12.0",
                protocolLabel = "GN Protocol 5.1",
            ),
            connectedCount = 2,
            linkedVolume = true,
            volumeStep = 9,
            startStep = 9,
            allMuted = false,
            activeProgramIndex = 0,
            activeProgramName = "All-Around",
            programs = listOf(
                ProgramSyncItem(0, "All-Around", "all_around"),
                ProgramSyncItem(1, "Hear in Noise", "noise"),
                ProgramSyncItem(2, "Music", "music"),
                ProgramSyncItem(3, "Outdoor", "outdoor"),
            ),
            favorites = listOf(
                FavoriteSyncItem("fav-office", "Quiet Office", "work", "All-Around", colorIndex = 0, colorArgb = 0xFF26D0CEL, pinned = true),
                FavoriteSyncItem("fav-dinner", "Loud Dinner", "restaurant", "Hear in Noise", colorIndex = 2, colorArgb = 0xFFF59E0BL, pinned = true),
                FavoriteSyncItem("fav-music", "Warm Music", "music", "Music", colorIndex = 4, colorArgb = 0xFFA78BFAL, pinned = false),
            ),
            activeSceneId = "fav-office",
            activeSceneName = "Quiet Office",
            activeSceneIconKey = "work",
            activeSceneColorIndex = 0,
            activeSceneColorArgb = 0xFF26D0CEL,
            quickSceneIds = listOf("fav-office", "fav-dinner"),
            sound = SoundSyncState(
                program = 0,
                bass = 0,
                middle = 1,
                treble = 2,
                presets = listOf("NOISE_FILTER", "SPEECH_CLARITY"),
                activePreset = null,
                canReset = true,
                enhancer = listOf(
                    EnhancerSyncControl(
                        control = "NOISE",
                        label = "Noise reduction",
                        selectedPosition = "NOISE_AUTO",
                        selectedLabel = "Auto",
                        positions = listOf(
                            EnhancerSyncOption("NOISE_OFF", "Off"),
                            EnhancerSyncOption("NOISE_MILD", "Mild"),
                            EnhancerSyncOption("NOISE_MODERATE", "Moderate"),
                            EnhancerSyncOption("NOISE_STRONG", "Max"),
                            EnhancerSyncOption("NOISE_AUTO", "Auto"),
                        ),
                    ),
                    EnhancerSyncControl(
                        control = "WIND",
                        label = "Wind noise",
                        selectedPosition = "WIND_MILD",
                        selectedLabel = "Mild",
                        positions = listOf(
                            EnhancerSyncOption("WIND_OFF", "Off"),
                            EnhancerSyncOption("WIND_MILD", "Mild"),
                            EnhancerSyncOption("WIND_MEDIUM", "Medium"),
                            EnhancerSyncOption("WIND_STRONG", "Strong"),
                        ),
                    ),
                ),
            ),
            demoMode = true,
            mediaRoutingToAids = true,
            callRoutingToAids = true,
            routingControlAvailable = true,
            updatedAtMs = System.currentTimeMillis(),
        )
    }
}

@Serializable
data class WearCommand(
    val type: String,
    val side: String? = null, // null = both, "LEFT", "RIGHT"
    val intArg: Int? = null,
    val intArg2: Int? = null,
    val intArg3: Int? = null,
    val strArg: String? = null,
    val boolArg: Boolean? = null,
) {
    fun encode(): ByteArray = OpenHearJson.encodeToString(serializer(), this).toByteArray(Charsets.UTF_8)

    companion object {
        const val STEP_VOLUME = "step_volume"
        const val SET_VOLUME_STEP = "set_volume_step"
        const val TOGGLE_MUTE = "toggle_mute"
        const val SELECT_PROGRAM = "select_program"
        const val NEXT_PROGRAM = "next_program"
        const val APPLY_FAVORITE = "apply_favorite"
        const val CYCLE_SCENE = "cycle_scene"
        const val TOGGLE_PRESET = "toggle_preset"
        const val SET_EQ = "set_eq"
        const val RESET_SOUND = "reset_sound"
        const val SET_ENHANCER = "set_enhancer"
        const val SET_TINNITUS = "set_tinnitus"
        const val SET_STREAM_STEP = "set_stream_step"
        const val TOGGLE_STREAM_MUTE = "toggle_stream_mute"
        const val TOGGLE_MIX_IN = "toggle_mix_in"
        const val RSSI_PULSE = "rssi_pulse"
        const val RECONNECT = "reconnect"
        const val TAKE_BACK = "take_back"
        const val TOGGLE_LIVE_LISTEN = "toggle_live_listen"
        const val CHIRP = "chirp"
        const val SET_MEDIA_ROUTING = "set_media_routing"
        const val SET_CALL_ROUTING = "set_call_routing"

        fun decode(bytes: ByteArray): WearCommand? =
            runCatching { OpenHearJson.decodeFromString(serializer(), bytes.toString(Charsets.UTF_8)) }.getOrNull()
    }
}

@Serializable
data class RssiUpdate(
    val leftRssi: Int? = null,
    val rightRssi: Int? = null,
    val timestampMs: Long = 0L,
) {
    fun encode(): ByteArray = OpenHearJson.encodeToString(serializer(), this).toByteArray(Charsets.UTF_8)

    companion object {
        fun decode(bytes: ByteArray): RssiUpdate? =
            runCatching { OpenHearJson.decodeFromString(serializer(), bytes.toString(Charsets.UTF_8)) }.getOrNull()
    }
}
