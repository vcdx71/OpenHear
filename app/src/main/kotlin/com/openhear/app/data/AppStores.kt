package com.openhear.app.data

import android.content.Context
import com.openhear.protocol.ButtonGesture
import com.openhear.protocol.Eq
import com.openhear.protocol.MappedAction
import com.openhear.protocol.Side
import com.openhear.protocol.SoundEnhancer
import com.openhear.protocol.SoundPresets
import com.openhear.sync.OpenHearJson
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable

enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark"),
    OLED("OLED"),
}

enum class ThemePalette(val label: String) {
    GRAPHITE("Graphite"),
    OCEAN("Ocean"),
    SAGE("Sage"),
    COPPER("Copper"),
    CRIMSON("Crimson"),
    SLATE("Slate"),
}

enum class SurfaceStyle(val label: String) {
    TONAL("Tonal"),
    OUTLINED("Outlined"),
    MINIMAL("Minimal"),
}

enum class LiveChipMode(val label: String) {
    BATTERY("Battery %"),
    VOLUME("Volume"),
    PROGRAM("Program"),
    SCENE("Scene"),
}

enum class LivePrimaryAction(val label: String) {
    SCENE_PICKER("Picker + Vol"),
    DIRECT_SCENES("3 Scene Pills"),
    CYCLE_SCENE("Cycle + Vol"),
    NEXT_PROGRAM("Prog + Vol"),
    MUTE("Mute + Vol"),
}

@Serializable
data class AppSettings(
    val themeMode: String = ThemeMode.SYSTEM.name,
    val themePalette: String = ThemePalette.GRAPHITE.name,
    val surfaceStyle: String = SurfaceStyle.TONAL.name,
    val dynamicColor: Boolean = false,
    val linkedVolume: Boolean = true,
    val confirmationTone: Boolean = true,
    val lowBatteryAlertPercent: Int = 20,
    val lowBatteryAlertEnabled: Boolean = true,
    val disconnectAlertEnabled: Boolean = true,
    val frequentDropAlertThreshold: Int = 4, // drops per hour
    val receiverErrorAlertEnabled: Boolean = true,
    val automationEnabled: Boolean = true,
    val externalIntentsEnabled: Boolean = false,
    val haWebhookUrl: String = "",
    val haBearerToken: String = "",
    val haAutoPublish: Boolean = false,
    val buttonWebhookUrl: String = "",
    val demoMode: Boolean = false,
    val customProgramNames: Map<Int, String> = emptyMap(),
    val customProgramIcons: Map<Int, String> = emptyMap(),
    val autoNoiseSuggestDb: Int = 72,
    val proDspMode: Boolean = true,
    val fineVolumeMode: Boolean = false,
    val startupSceneEnabled: Boolean = false,
    val startupSceneId: String? = null,
    val startupSceneOnlyAfterReboot: Boolean = true,
    val liveUpdatePillEnabled: Boolean = true,
    val liveUpdateChipMode: String = LiveChipMode.BATTERY.name,
    val liveUpdatePrimaryAction: String = LivePrimaryAction.SCENE_PICKER.name,
    val liveUpdateSceneIds: List<String> = emptyList(),
    val hideSystemHearingPill: Boolean = true,
    val savedBroadcastCodes: Map<String, String> = emptyMap(),
) {
    fun theme(): ThemeMode = runCatching { ThemeMode.valueOf(themeMode) }.getOrDefault(ThemeMode.SYSTEM)
    fun palette(): ThemePalette = runCatching { ThemePalette.valueOf(themePalette) }.getOrDefault(ThemePalette.GRAPHITE)
    fun surfaceStyle(): SurfaceStyle = runCatching { SurfaceStyle.valueOf(surfaceStyle) }.getOrDefault(SurfaceStyle.TONAL)
    fun liveChipMode(): LiveChipMode = runCatching { LiveChipMode.valueOf(liveUpdateChipMode) }.getOrDefault(LiveChipMode.BATTERY)
    fun livePrimaryAction(): LivePrimaryAction = runCatching { LivePrimaryAction.valueOf(liveUpdatePrimaryAction) }.getOrDefault(LivePrimaryAction.SCENE_PICKER)

    /** Resolves chosen Live Update favorite scenes in saved order, falling back to pinned/all scenes. */
    fun pillScenes(all: List<FavoriteScene>): List<FavoriteScene> {
        if (all.isEmpty()) return emptyList()
        val chosen = liveUpdateSceneIds.mapNotNull { id -> all.firstOrNull { it.id == id } }
        if (chosen.isNotEmpty()) return chosen
        val pinned = all.filter { it.pinned }
        return pinned.ifEmpty { all }
    }
}

@Serializable
data class FavoriteScene(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val iconKey: String = "star",
    val colorIndex: Int = 0,
    val pinned: Boolean = true,
    val program: Int? = null,
    val programLabel: String? = null,
    val leftVolumeRaw: Int? = null,
    val rightVolumeRaw: Int? = null,
    val streamVolumeRaw: Int? = null,
    val presetName: String? = null,
    val eqBass: Int? = null,
    val eqMiddle: Int? = null,
    val eqTreble: Int? = null,
    val crossoverLow: Int? = null,
    val crossoverHigh: Int? = null,
    val eqBands: List<Int>? = null,
    val enhancerPositions: List<String> = emptyList(),
    val tinnitusVariation: Int? = null,
    val tinnitusNature: Int? = null,
    val tinnitusHighPass: Int? = null,
    val tinnitusLowPass: Int? = null,
    // Automation rules
    val autoApply: Boolean = false,
    val geofenceLat: Double? = null,
    val geofenceLng: Double? = null,
    val geofenceRadiusM: Int = 150,
    val locationLabel: String = "",
    val wifiSsids: List<String> = emptyList(),
    val scheduleEnabled: Boolean = false,
    val scheduleStartMin: Int = 9 * 60,
    val scheduleEndMin: Int = 17 * 60,
    val scheduleDaysMask: Int = 0b0111110, // Mon..Fri (bit 0 = Sun)
) {
    fun eqOrNull(): Eq? = if (eqBass != null && eqMiddle != null && eqTreble != null) {
        Eq(eqBass, eqMiddle, eqTreble)
    } else null

    fun hasProGain(): Boolean =
        crossoverLow != null || crossoverHigh != null || (eqBands != null && eqBands.size == 10)

    fun presetOrNull(): SoundPresets.Kind? = presetName?.let {
        runCatching { SoundPresets.Kind.valueOf(it) }.getOrNull()
    }

    fun enhancerOrEmpty(): List<SoundEnhancer.Position> = enhancerPositions.mapNotNull {
        runCatching { SoundEnhancer.Position.valueOf(it) }.getOrNull()
    }

    fun hasTrigger(): Boolean =
        (geofenceLat != null && geofenceLng != null) || wifiSsids.isNotEmpty() || scheduleEnabled

    /**
     * Merges live hearing-aid sound settings from [live] into this scene while preserving the
     * scene's identity, appearance, pin state, and automation triggers.
     */
    fun withCapturedSound(live: FavoriteScene): FavoriteScene {
        val hasLiveSound = live.eqOrNull() != null || live.presetName != null ||
            live.hasProGain() || live.enhancerPositions.isNotEmpty() ||
            live.tinnitusVariation != null || live.tinnitusNature != null ||
            live.tinnitusHighPass != null || live.tinnitusLowPass != null
        return copy(
            program = live.program ?: program,
            programLabel = if (live.program != null) live.programLabel else programLabel,
            leftVolumeRaw = live.leftVolumeRaw ?: leftVolumeRaw,
            rightVolumeRaw = live.rightVolumeRaw ?: rightVolumeRaw,
            streamVolumeRaw = live.streamVolumeRaw ?: streamVolumeRaw,
            presetName = if (hasLiveSound) live.presetName else presetName,
            eqBass = if (hasLiveSound) live.eqBass else eqBass,
            eqMiddle = if (hasLiveSound) live.eqMiddle else eqMiddle,
            eqTreble = if (hasLiveSound) live.eqTreble else eqTreble,
            crossoverLow = if (hasLiveSound) live.crossoverLow else crossoverLow,
            crossoverHigh = if (hasLiveSound) live.crossoverHigh else crossoverHigh,
            eqBands = if (hasLiveSound) live.eqBands else eqBands,
            enhancerPositions = if (hasLiveSound) live.enhancerPositions else enhancerPositions,
            tinnitusVariation = if (hasLiveSound) live.tinnitusVariation else tinnitusVariation,
            tinnitusNature = if (hasLiveSound) live.tinnitusNature else tinnitusNature,
            tinnitusHighPass = if (hasLiveSound) live.tinnitusHighPass else tinnitusHighPass,
            tinnitusLowPass = if (hasLiveSound) live.tinnitusLowPass else tinnitusLowPass,
        )
    }

    /** True when all captured acoustic settings (program, volume, stream, EQ/Pro, preset, filters, tinnitus) match [other]. */
    fun hasSameSoundAs(other: FavoriteScene): Boolean =
        program == other.program &&
            leftVolumeRaw == other.leftVolumeRaw &&
            rightVolumeRaw == other.rightVolumeRaw &&
            streamVolumeRaw == other.streamVolumeRaw &&
            presetName == other.presetName &&
            eqBass == other.eqBass &&
            eqMiddle == other.eqMiddle &&
            eqTreble == other.eqTreble &&
            crossoverLow == other.crossoverLow &&
            crossoverHigh == other.crossoverHigh &&
            eqBands == other.eqBands &&
            enhancerPositions.toSet() == other.enhancerPositions.toSet() &&
            tinnitusVariation == other.tinnitusVariation &&
            tinnitusNature == other.tinnitusNature &&
            tinnitusHighPass == other.tinnitusHighPass &&
            tinnitusLowPass == other.tinnitusLowPass
}

enum class ScenePart(val label: String) {
    PROGRAM("Program"),
    VOLUME("Volume"),
    SOUND("EQ / Preset"),
    ENHANCER("Enhancer"),
    TINNITUS("Tinnitus"),
    STREAM("Stream level"),
}

enum class ScenePartStatus { DONE, SKIPPED, FAILED }

data class SceneApplyProgress(
    val sceneId: String,
    val sceneName: String,
    val running: Boolean,
    val current: ScenePart?,
    val results: Map<ScenePart, ScenePartStatus>,
    val finishedAtMs: Long = 0L,
)

class PreferencesStore private constructor(context: Context) {
    private val prefs = context.getSharedPreferences("openhear_prefs", Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<AppSettings> = _settings

    private fun load(): AppSettings {
        val raw = prefs.getString("settings_json", null) ?: return AppSettings()
        return runCatching { OpenHearJson.decodeFromString(AppSettings.serializer(), raw) }
            .getOrDefault(AppSettings())
    }

    fun update(transform: (AppSettings) -> AppSettings) {
        val next = transform(_settings.value)
        replace(next)
    }

    fun replace(next: AppSettings) {
        _settings.value = next
        prefs.edit().putString("settings_json", OpenHearJson.encodeToString(AppSettings.serializer(), next)).apply()
    }

    fun rememberSide(address: String, side: Side) {
        prefs.edit().putString("side_${address.uppercase()}", side.name).apply()
    }

    fun sideOf(address: String): Side? =
        prefs.getString("side_${address.uppercase()}", null)?.let { runCatching { Side.valueOf(it) }.getOrNull() }

    fun displayProgramName(index: Int, rawName: String?): String =
        _settings.value.customProgramNames[index]?.takeIf { it.isNotBlank() }
            ?: rawName?.takeIf { it.isNotBlank() }
            ?: "Program ${index + 1}"

    companion object {
        @Volatile private var instance: PreferencesStore? = null
        fun get(context: Context): PreferencesStore = instance ?: synchronized(this) {
            instance ?: PreferencesStore(context.applicationContext).also { instance = it }
        }
    }
}

class FavoriteStore private constructor(context: Context) {
    private val prefs = context.getSharedPreferences("openhear_favorites", Context.MODE_PRIVATE)
    private val _favorites = MutableStateFlow(load())
    val favorites: StateFlow<List<FavoriteScene>> = _favorites

    @Serializable
    private data class Wrapper(val items: List<FavoriteScene> = emptyList())

    private fun load(): List<FavoriteScene> {
        val raw = prefs.getString("scenes_json", null) ?: return defaultSeeds()
        return runCatching { OpenHearJson.decodeFromString(Wrapper.serializer(), raw).items }
            .getOrDefault(emptyList())
    }

    private fun persist(list: List<FavoriteScene>) {
        _favorites.value = list
        prefs.edit().putString("scenes_json", OpenHearJson.encodeToString(Wrapper.serializer(), Wrapper(list))).apply()
    }

    fun upsert(scene: FavoriteScene) {
        val cur = _favorites.value.toMutableList()
        val idx = cur.indexOfFirst { it.id == scene.id }
        if (idx >= 0) cur[idx] = scene else cur.add(0, scene)
        persist(cur)
    }

    fun delete(id: String) {
        persist(_favorites.value.filterNot { it.id == id })
    }

    fun replaceAll(list: List<FavoriteScene>) {
        persist(list)
    }

    fun mergeAll(incoming: List<FavoriteScene>) {
        val cur = _favorites.value.toMutableList()
        for (scene in incoming) {
            val idx = cur.indexOfFirst { it.id == scene.id }
            if (idx >= 0) cur[idx] = scene else cur.add(scene)
        }
        persist(cur)
    }

    fun byId(id: String): FavoriteScene? = _favorites.value.firstOrNull { it.id == id }

    fun byName(name: String): FavoriteScene? =
        _favorites.value.firstOrNull { it.name.equals(name.trim(), ignoreCase = true) }

    private fun defaultSeeds(): List<FavoriteScene> = listOf(
        FavoriteScene(
            id = "seed-focus-office",
            name = "Quiet Office",
            iconKey = "work",
            colorIndex = 0,
            pinned = true,
            program = 0,
            programLabel = "All-Around",
            eqBass = -1,
            eqMiddle = 1,
            eqTreble = 2,
            enhancerPositions = listOf(SoundEnhancer.Position.NOISE_MILD.name),
        ),
        FavoriteScene(
            id = "seed-restaurant",
            name = "Noisy Restaurant",
            iconKey = "restaurant",
            colorIndex = 2,
            pinned = true,
            program = 1,
            programLabel = "Hear in Noise",
            presetName = SoundPresets.Kind.SPEECH_CLARITY.name,
            eqBass = -2,
            eqMiddle = 4,
            eqTreble = 5,
            enhancerPositions = listOf(
                SoundEnhancer.Position.NOISE_STRONG.name,
                SoundEnhancer.Position.FOCUS_NARROW.name,
            ),
        ),
        FavoriteScene(
            id = "seed-music",
            name = "Warm Music",
            iconKey = "music",
            colorIndex = 4,
            pinned = false,
            program = 2,
            programLabel = "Music",
            eqBass = 3,
            eqMiddle = 0,
            eqTreble = 2,
            enhancerPositions = listOf(SoundEnhancer.Position.NOISE_OFF.name),
        ),
    )

    companion object {
        @Volatile private var instance: FavoriteStore? = null
        fun get(context: Context): FavoriteStore = instance ?: synchronized(this) {
            instance ?: FavoriteStore(context.applicationContext).also { instance = it }
        }
    }
}

class ButtonMappingStore private constructor(context: Context) {
    private val prefs = context.getSharedPreferences("openhear_buttons", Context.MODE_PRIVATE)
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version

    private fun key(side: Side, gesture: ButtonGesture) = "${side.name}_${gesture.name}"

    fun get(side: Side?, gesture: ButtonGesture): MappedAction {
        if (side == null) return MappedAction.AID_DEFAULT
        val raw = prefs.getString(key(side, gesture), null) ?: return MappedAction.AID_DEFAULT
        return runCatching { MappedAction.valueOf(raw) }.getOrDefault(MappedAction.AID_DEFAULT)
    }

    fun set(side: Side, gesture: ButtonGesture, action: MappedAction) {
        prefs.edit().putString(key(side, gesture), action.name).apply()
        _version.value++
    }

    fun isUntouched(side: Side?): Boolean {
        if (side == null) return true
        return ButtonGesture.entries.all { get(side, it) == MappedAction.AID_DEFAULT }
    }

    fun resetAll() {
        prefs.edit().clear().apply()
        _version.value++
    }

    fun exportAll(): Map<String, String> = buildMap {
        for (side in Side.entries) {
            for (gesture in ButtonGesture.entries) {
                val action = get(side, gesture)
                if (action != MappedAction.AID_DEFAULT) {
                    put(key(side, gesture), action.name)
                }
            }
        }
    }

    fun customCount(): Int = exportAll().size

    fun replaceAll(mappings: Map<String, String>) {
        val editor = prefs.edit().clear()
        for (side in Side.entries) {
            for (gesture in ButtonGesture.entries) {
                val k = key(side, gesture)
                val raw = mappings[k] ?: continue
                val action = runCatching { MappedAction.valueOf(raw) }.getOrNull() ?: continue
                if (action != MappedAction.AID_DEFAULT) {
                    editor.putString(k, action.name)
                }
            }
        }
        editor.apply()
        _version.value++
    }

    companion object {
        @Volatile private var instance: ButtonMappingStore? = null
        fun get(context: Context): ButtonMappingStore = instance ?: synchronized(this) {
            instance ?: ButtonMappingStore(context.applicationContext).also { instance = it }
        }
    }
}
