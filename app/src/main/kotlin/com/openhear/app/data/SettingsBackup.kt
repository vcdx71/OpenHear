package com.openhear.app.data

import android.content.Context
import android.net.Uri
import com.openhear.app.BuildConfig
import com.openhear.app.extras.MediaBridgeService
import com.openhear.app.service.Cmd
import com.openhear.app.service.OpenHearService
import com.openhear.protocol.ButtonGesture
import com.openhear.protocol.Eq
import com.openhear.protocol.MappedAction
import com.openhear.protocol.Side
import com.openhear.protocol.SoundEnhancer
import com.openhear.protocol.SoundPresets
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class SettingsBackup(
    val format: String = SettingsBackupCodec.FORMAT_ID,
    val schemaVersion: Int = SettingsBackupCodec.SCHEMA_VERSION,
    val appVersion: String = "",
    val exportedAtMs: Long = 0L,
    val includesSecrets: Boolean = true,
    val settings: AppSettings = AppSettings(),
    val scenes: List<FavoriteScene> = emptyList(),
    val buttonMappings: Map<String, String> = emptyMap(),
)

data class BackupSummary(
    val appVersion: String,
    val exportedAtMs: Long,
    val sceneCount: Int,
    val customButtonCount: Int,
    val customProgramCount: Int,
    val includesSecrets: Boolean,
    val hasWebhooks: Boolean,
    val broadcastCodeCount: Int,
    val themeSummary: String,
)

data class RestoreOptions(
    val replaceScenes: Boolean = true,
    val restoreSecrets: Boolean = true,
)

data class PreparedRestore(
    val settings: AppSettings,
    val scenes: List<FavoriteScene>,
    val buttonMappings: Map<String, String>,
    val restoredSecrets: Boolean,
    val summary: BackupSummary,
)

/**
 * Pure-JVM codec, validator, sanitizer, and merge engine for OpenHear JSON settings backups.
 * Android Keystore BLE bonds are intentionally excluded from backups.
 */
object SettingsBackupCodec {
    const val FORMAT_ID = "openhear-settings-backup"
    const val SCHEMA_VERSION = 1
    const val MAX_BACKUP_BYTES = 2 * 1024 * 1024

    @OptIn(ExperimentalSerializationApi::class)
    val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
        prettyPrintIndent = "  "
        isLenient = true
    }

    fun build(
        settings: AppSettings,
        scenes: List<FavoriteScene>,
        buttonMappings: Map<String, String>,
        appVersion: String,
        exportedAtMs: Long = System.currentTimeMillis(),
        includeSecrets: Boolean = true,
    ): SettingsBackup {
        val cleanSettings = if (includeSecrets) {
            settings.copy(demoMode = false)
        } else {
            settings.copy(
                demoMode = false,
                haWebhookUrl = "",
                haBearerToken = "",
                buttonWebhookUrl = "",
                savedBroadcastCodes = emptyMap(),
            )
        }
        return SettingsBackup(
            format = FORMAT_ID,
            schemaVersion = SCHEMA_VERSION,
            appVersion = appVersion,
            exportedAtMs = exportedAtMs,
            includesSecrets = includeSecrets,
            settings = cleanSettings,
            scenes = scenes,
            buttonMappings = sanitizeButtonMappings(buttonMappings),
        )
    }

    fun encode(backup: SettingsBackup): String =
        json.encodeToString(SettingsBackup.serializer(), backup)

    fun decode(raw: String): Result<SettingsBackup> {
        if (raw.isBlank()) {
            return Result.failure(IllegalArgumentException("Backup file is empty."))
        }
        if (raw.toByteArray(Charsets.UTF_8).size > MAX_BACKUP_BYTES) {
            return Result.failure(IllegalArgumentException("Backup file is too large (max 2 MB)."))
        }
        val parsed = runCatching {
            json.decodeFromString(SettingsBackup.serializer(), raw)
        }.getOrElse {
            return Result.failure(IllegalArgumentException("Not a valid OpenHear backup file."))
        }
        if (parsed.format != FORMAT_ID) {
            return Result.failure(IllegalArgumentException("This file is not an OpenHear settings backup."))
        }
        if (parsed.schemaVersion < 1 || parsed.schemaVersion > SCHEMA_VERSION) {
            return Result.failure(
                IllegalArgumentException(
                    "Backup format v${parsed.schemaVersion} requires a newer version of OpenHear.",
                ),
            )
        }
        return Result.success(parsed)
    }

    fun summarize(backup: SettingsBackup): BackupSummary {
        val validButtons = sanitizeButtonMappings(backup.buttonMappings)
        val validScenes = sanitizeScenes(backup.scenes)
        val s = backup.settings
        val hasWebhooks = backup.includesSecrets && (
            s.haWebhookUrl.isNotBlank() ||
                s.haBearerToken.isNotBlank() ||
                s.buttonWebhookUrl.isNotBlank()
            )
        val broadcastCount = if (backup.includesSecrets) {
            s.savedBroadcastCodes.count { (k, v) -> k.isNotBlank() && v.isNotBlank() }
        } else 0
        val paletteLabel = if (s.dynamicColor) "Wallpaper" else s.palette().label
        val themeSummary = "${s.theme().label} · $paletteLabel · ${s.surfaceStyle().label}"
        return BackupSummary(
            appVersion = backup.appVersion.ifBlank { "unknown" },
            exportedAtMs = backup.exportedAtMs,
            sceneCount = validScenes.size,
            customButtonCount = validButtons.size,
            customProgramCount = s.customProgramNames.count { (k, v) -> k in 0..7 && v.isNotBlank() },
            includesSecrets = backup.includesSecrets,
            hasWebhooks = hasWebhooks,
            broadcastCodeCount = broadcastCount,
            themeSummary = themeSummary,
        )
    }

    fun prepareRestore(
        backup: SettingsBackup,
        currentSettings: AppSettings,
        currentScenes: List<FavoriteScene>,
        options: RestoreOptions = RestoreOptions(),
    ): PreparedRestore {
        val incomingScenes = sanitizeScenes(backup.scenes)
        val finalScenes = if (options.replaceScenes) {
            incomingScenes
        } else {
            val merged = currentScenes.toMutableList()
            for (scene in incomingScenes) {
                val idx = merged.indexOfFirst { it.id == scene.id }
                if (idx >= 0) merged[idx] = scene else merged.add(scene)
            }
            merged
        }
        val validSceneIds = finalScenes.map { it.id }.toSet()
        val applySecrets = backup.includesSecrets && options.restoreSecrets

        val src = backup.settings
        val restoredHaUrl = if (applySecrets) src.haWebhookUrl.trim() else currentSettings.haWebhookUrl
        val restoredHaToken = if (applySecrets) src.haBearerToken.trim() else currentSettings.haBearerToken
        val restoredButtonUrl = if (applySecrets) src.buttonWebhookUrl.trim() else currentSettings.buttonWebhookUrl
        val restoredCodes = if (applySecrets) {
            src.savedBroadcastCodes
                .filter { (k, v) -> k.isNotBlank() && v.isNotBlank() }
                .mapKeys { it.key.trim() }
                .mapValues { it.value.trim() }
        } else {
            currentSettings.savedBroadcastCodes
        }

        val resolvedStartupId = src.startupSceneId?.takeIf { it in validSceneIds }
        val resolvedLiveSceneIds = src.liveUpdateSceneIds
            .filter { it in validSceneIds }
            .distinct()

        val cleanSettings = src.copy(
            themeMode = src.theme().name,
            themePalette = src.palette().name,
            surfaceStyle = src.surfaceStyle().name,
            liveUpdateChipMode = src.liveChipMode().name,
            liveUpdatePrimaryAction = src.livePrimaryAction().name,
            lowBatteryAlertPercent = src.lowBatteryAlertPercent.coerceIn(5, 50),
            frequentDropAlertThreshold = src.frequentDropAlertThreshold.coerceIn(1, 20),
            autoNoiseSuggestDb = src.autoNoiseSuggestDb.coerceIn(40, 100),
            demoMode = currentSettings.demoMode,
            haWebhookUrl = restoredHaUrl,
            haBearerToken = restoredHaToken,
            haAutoPublish = src.haAutoPublish && restoredHaUrl.isNotBlank(),
            buttonWebhookUrl = restoredButtonUrl,
            savedBroadcastCodes = restoredCodes,
            customProgramNames = src.customProgramNames
                .filter { (k, v) -> k in 0..7 && v.isNotBlank() }
                .mapValues { it.value.trim() },
            customProgramIcons = src.customProgramIcons
                .filter { (k, v) -> k in 0..7 && v.isNotBlank() }
                .mapValues { it.value.trim() },
            startupSceneId = resolvedStartupId,
            startupSceneEnabled = src.startupSceneEnabled && resolvedStartupId != null,
            liveUpdateSceneIds = resolvedLiveSceneIds,
        )

        val cleanButtons = sanitizeButtonMappings(backup.buttonMappings)
        val summary = summarize(
            backup.copy(
                includesSecrets = applySecrets,
                settings = cleanSettings,
                scenes = finalScenes,
                buttonMappings = cleanButtons,
            ),
        )
        return PreparedRestore(
            settings = cleanSettings,
            scenes = finalScenes,
            buttonMappings = cleanButtons,
            restoredSecrets = applySecrets,
            summary = summary,
        )
    }

    fun suggestedFileName(nowMs: Long = System.currentTimeMillis()): String {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date(nowMs))
        return "openhear-backup-$stamp.json"
    }

    internal fun sanitizeButtonMappings(raw: Map<String, String>): Map<String, String> = buildMap {
        for (side in Side.entries) {
            for (gesture in ButtonGesture.entries) {
                val k = "${side.name}_${gesture.name}"
                val actionName = raw[k] ?: continue
                val action = runCatching { MappedAction.valueOf(actionName) }.getOrNull() ?: continue
                if (action != MappedAction.AID_DEFAULT) {
                    put(k, action.name)
                }
            }
        }
    }

    internal fun sanitizeScenes(raw: List<FavoriteScene>): List<FavoriteScene> {
        val seenIds = HashSet<String>()
        val out = ArrayList<FavoriteScene>(raw.size)
        for (scene in raw) {
            val name = scene.name.trim()
            if (name.isEmpty()) continue
            val id = scene.id.trim().ifEmpty { UUID.randomUUID().toString() }
            if (!seenIds.add(id)) continue
            val validPreset = scene.presetName?.let {
                runCatching { SoundPresets.Kind.valueOf(it) }.getOrNull()?.name
            }
            val validEnhancers = scene.enhancerPositions.mapNotNull {
                runCatching { SoundEnhancer.Position.valueOf(it) }.getOrNull()?.name
            }.distinct()
            val validBands = scene.eqBands?.takeIf { it.size == 10 }?.map { it.coerceIn(Eq.MIN, Eq.MAX) }
            val hasGeo = scene.geofenceLat != null && scene.geofenceLng != null &&
                scene.geofenceLat in -90.0..90.0 && scene.geofenceLng in -180.0..180.0
            out += scene.copy(
                id = id,
                name = name,
                iconKey = scene.iconKey.trim().ifEmpty { "star" },
                colorIndex = scene.colorIndex.coerceAtLeast(0),
                program = scene.program?.takeIf { it in 0..7 },
                programLabel = scene.programLabel?.trim()?.takeIf { it.isNotEmpty() },
                leftVolumeRaw = scene.leftVolumeRaw?.coerceIn(0, 255),
                rightVolumeRaw = scene.rightVolumeRaw?.coerceIn(0, 255),
                streamVolumeRaw = scene.streamVolumeRaw?.coerceIn(0, 255),
                presetName = validPreset,
                eqBass = scene.eqBass?.coerceIn(Eq.MIN, Eq.MAX),
                eqMiddle = scene.eqMiddle?.coerceIn(Eq.MIN, Eq.MAX),
                eqTreble = scene.eqTreble?.coerceIn(Eq.MIN, Eq.MAX),
                crossoverLow = scene.crossoverLow?.coerceIn(0, 7),
                crossoverHigh = scene.crossoverHigh?.coerceIn(0, 7),
                eqBands = validBands,
                enhancerPositions = validEnhancers,
                tinnitusVariation = scene.tinnitusVariation?.coerceIn(0, 3),
                tinnitusNature = scene.tinnitusNature?.coerceIn(-1, 5),
                tinnitusHighPass = scene.tinnitusHighPass?.coerceIn(0, 5),
                tinnitusLowPass = scene.tinnitusLowPass?.coerceIn(0, 6),
                geofenceLat = if (hasGeo) scene.geofenceLat else null,
                geofenceLng = if (hasGeo) scene.geofenceLng else null,
                geofenceRadiusM = scene.geofenceRadiusM.coerceIn(50, 2000),
                locationLabel = scene.locationLabel.trim(),
                wifiSsids = scene.wifiSsids.map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
                scheduleStartMin = scene.scheduleStartMin.coerceIn(0, 1439),
                scheduleEndMin = scene.scheduleEndMin.coerceIn(0, 1439),
                scheduleDaysMask = scene.scheduleDaysMask and 0x7F,
            )
        }
        return out
    }
}

object SettingsBackupStore {

    fun createSnapshot(context: Context, includeSecrets: Boolean): SettingsBackup {
        val prefs = PreferencesStore.get(context)
        val favs = FavoriteStore.get(context)
        val buttons = ButtonMappingStore.get(context)
        return SettingsBackupCodec.build(
            settings = prefs.settings.value,
            scenes = favs.favorites.value,
            buttonMappings = buttons.exportAll(),
            appVersion = BuildConfig.VERSION_NAME,
            exportedAtMs = System.currentTimeMillis(),
            includeSecrets = includeSecrets,
        )
    }

    fun exportToUri(context: Context, uri: Uri, includeSecrets: Boolean): Result<BackupSummary> = runCatching {
        val backup = createSnapshot(context, includeSecrets)
        val payload = SettingsBackupCodec.encode(backup).toByteArray(Charsets.UTF_8)
        val cr = context.contentResolver
        val stream = runCatching { cr.openOutputStream(uri, "wt") }.getOrNull()
            ?: runCatching { cr.openOutputStream(uri, "w") }.getOrNull()
            ?: cr.openOutputStream(uri)
            ?: error("Unable to open destination file.")
        stream.use { it.write(payload); it.flush() }
        val summary = SettingsBackupCodec.summarize(backup)
        OpenHearService.addLog(
            "backup exported (${summary.sceneCount} scenes, ${summary.customButtonCount} buttons, secrets=$includeSecrets)",
        )
        summary
    }

    fun readFromUri(context: Context, uri: Uri): Result<SettingsBackup> = runCatching {
        val stream = context.contentResolver.openInputStream(uri)
            ?: error("Unable to read selected file.")
        val bytes = stream.use { input ->
            val buf = ByteArray(8192)
            val out = ByteArrayOutputStream()
            var total = 0
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                total += n
                if (total > SettingsBackupCodec.MAX_BACKUP_BYTES) {
                    throw IllegalArgumentException("Backup file is too large (max 2 MB).")
                }
                out.write(buf, 0, n)
            }
            out.toByteArray()
        }
        SettingsBackupCodec.decode(bytes.toString(Charsets.UTF_8)).getOrThrow()
    }

    fun applyRestore(
        context: Context,
        backup: SettingsBackup,
        options: RestoreOptions = RestoreOptions(),
    ): BackupSummary {
        val prefs = PreferencesStore.get(context)
        val favs = FavoriteStore.get(context)
        val buttons = ButtonMappingStore.get(context)

        val prepared = SettingsBackupCodec.prepareRestore(
            backup = backup,
            currentSettings = prefs.settings.value,
            currentScenes = favs.favorites.value,
            options = options,
        )

        favs.replaceAll(prepared.scenes)
        buttons.replaceAll(prepared.buttonMappings)
        prefs.replace(prepared.settings)

        val curActive = OpenHearService.activeSceneId.value
        if (curActive != null && prepared.scenes.none { it.id == curActive }) {
            OpenHearService.activeSceneId.value = null
        }
        if (prepared.settings.hideSystemHearingPill) {
            MediaBridgeService.syncSystemHearingPill(context)
        }
        OpenHearService.send(Cmd.RefreshSoundUi)
        OpenHearService.requestSyncNow.tryEmit(Unit)
        OpenHearService.addLog(
            "backup restored (${prepared.summary.sceneCount} scenes, ${prepared.summary.customButtonCount} buttons, secrets=${prepared.restoredSecrets})",
        )
        return prepared.summary
    }
}
