package com.openhear.app.extras

import android.Manifest
import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.NoiseSuppressor
import android.media.session.MediaSessionManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiInfo
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.view.KeyEvent
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.openhear.app.data.FavoriteScene
import com.openhear.app.data.FavoriteStore
import com.openhear.app.data.PreferencesStore
import com.openhear.app.service.Cmd
import com.openhear.app.service.OpenHearService
import com.openhear.sync.WearStateSnapshot
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.util.Calendar
import kotlin.math.log10
import kotlin.math.sqrt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import org.json.JSONObject

/**
 * Dual-purpose audio engine:
 *  1) Ambient dB SPL meter (estimates room loudness and suggests Noise Filter / Speech Clarity).
 *  2) Live Listen (phone-as-remote-mic streamed to active Bluetooth / LE Audio hearing aids).
 */
object LiveListenEngine {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var meterJob: Job? = null
    private var listenJob: Job? = null

    val metering = MutableStateFlow(false)
    val running = MutableStateFlow(false)
    val currentDb = MutableStateFlow<Float?>(null)
    val peakDb = MutableStateFlow<Float?>(null)
    val gainBoost = MutableStateFlow(1.6f)
    val noiseSuppression = MutableStateFlow(true)
    val error = MutableStateFlow<String?>(null)

    fun hasMicPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    fun toggle(context: Context) {
        if (running.value) stopLiveListen() else startLiveListen(context)
    }

    @SuppressLint("MissingPermission")
    fun startMeter(context: Context) {
        if (metering.value || running.value) return
        if (!hasMicPermission(context)) {
            error.value = "Microphone permission required for dB meter."
            return
        }
        error.value = null
        metering.value = true
        peakDb.value = null
        meterJob = scope.launch {
            val sr = 16_000
            val minBuf = AudioRecord.getMinBufferSize(sr, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val bufSize = maxOf(minBuf, 2048)
            val rec = AudioRecord(MediaRecorder.AudioSource.MIC, sr, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufSize)
            if (rec.state != AudioRecord.STATE_INITIALIZED) {
                error.value = "Could not open microphone."
                metering.value = false
                return@launch
            }
            val buf = ShortArray(1024)
            try {
                rec.startRecording()
                while (isActive && metering.value) {
                    val n = rec.read(buf, 0, buf.size)
                    if (n > 0) updateDb(buf, n)
                }
            } finally {
                runCatching { rec.stop() }
                runCatching { rec.release() }
                metering.value = false
            }
        }
    }

    fun stopMeter() {
        metering.value = false
        meterJob?.cancel()
        meterJob = null
    }

    @SuppressLint("MissingPermission")
    fun startLiveListen(context: Context) {
        stopMeter()
        if (running.value) return
        if (!hasMicPermission(context)) {
            error.value = "Microphone permission required for Live Listen."
            return
        }
        error.value = null
        running.value = true
        listenJob = scope.launch {
            val sr = 24_000
            val inMin = AudioRecord.getMinBufferSize(sr, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val outMin = AudioTrack.getMinBufferSize(sr, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val rec = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                sr,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(inMin, 2048),
            )
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sr)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build(),
                )
                .setBufferSizeInBytes(maxOf(outMin, 2048))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()

            if (rec.state != AudioRecord.STATE_INITIALIZED) {
                error.value = "Microphone failed to initialize."
                runCatching { track.release() }
                running.value = false
                return@launch
            }
            val ns = if (noiseSuppression.value && NoiseSuppressor.isAvailable()) {
                runCatching { NoiseSuppressor.create(rec.audioSessionId)?.apply { enabled = true } }.getOrNull()
            } else null

            val buf = ShortArray(480) // 20 ms low-latency frame
            val out = ShortArray(480)
            var prevIn = 0f
            var prevOut = 0f
            try {
                rec.startRecording()
                track.play()
                OpenHearService.addLog("Live Listen started (phone mic -> aids)")
                while (isActive && running.value) {
                    val n = rec.read(buf, 0, buf.size)
                    if (n <= 0) continue
                    updateDb(buf, n)
                    val g = gainBoost.value.coerceIn(0.5f, 4.0f)
                    // Gentle 120 Hz high-pass to reduce table rumble + soft clip protection
                    for (i in 0 until n) {
                        val x = buf[i].toFloat()
                        val hp = 0.96f * (prevOut + x - prevIn)
                        prevIn = x
                        prevOut = hp
                        val scaled = (hp * g).coerceIn(-29_000f, 29_000f)
                        out[i] = scaled.toInt().toShort()
                    }
                    track.write(out, 0, n)
                }
            } catch (t: Throwable) {
                error.value = t.message
            } finally {
                runCatching { ns?.release() }
                runCatching { rec.stop(); rec.release() }
                runCatching { track.stop(); track.release() }
                running.value = false
                OpenHearService.addLog("Live Listen stopped")
                OpenHearService.requestSyncNow.tryEmit(Unit)
            }
        }
        OpenHearService.requestSyncNow.tryEmit(Unit)
    }

    fun stopLiveListen() {
        running.value = false
        listenJob?.cancel()
        listenJob = null
    }

    private fun updateDb(buf: ShortArray, count: Int) {
        var sum = 0.0
        for (i in 0 until count) {
            val s = buf[i].toDouble()
            sum += s * s
        }
        val rms = sqrt(sum / count).coerceAtLeast(1.0)
        // Approximate calibrated SPL offset (phone MEMS mics vary ~±5 dB)
        val db = (20.0 * log10(rms / 32767.0) + 96.0).toFloat().coerceIn(28f, 115f)
        val prev = currentDb.value
        val smooth = if (prev == null) db else prev * 0.72f + db * 0.28f
        currentDb.value = smooth
        val pk = peakDb.value
        if (pk == null || smooth > pk) peakDb.value = smooth
    }

    fun loudnessCategory(db: Float?): String = when {
        db == null -> "Idle"
        db < 42f -> "Whisper quiet"
        db < 55f -> "Quiet room"
        db < 66f -> "Normal conversation"
        db < 76f -> "Busy / cafe"
        db < 86f -> "Loud crowd / traffic"
        else -> "Very loud (protect ears)"
    }
}

/** Media controller bridge and optional duplicate system hearing-aid pill snoozer. */
class MediaBridgeService : NotificationListenerService() {
    override fun onListenerConnected() {
        instance = this
        suppressSystemHearingPillIfNeeded()
    }

    override fun onListenerDisconnected() {
        if (instance === this) instance = null
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn != null && isSystemHearingPill(sbn)) {
            suppressSystemHearingPillIfNeeded(single = sbn)
        }
    }

    fun suppressSystemHearingPillIfNeeded(single: StatusBarNotification? = null) {
        if (!shouldSuppressSystemHearingPill(this)) return
        val now = System.currentTimeMillis()
        if (now - lastSnoozeAttemptMs < 4_000L) return
        val candidates = if (single != null) listOf(single)
        else runCatching { activeNotifications?.toList().orEmpty() }.getOrDefault(emptyList())
        val hit = candidates.firstOrNull(::isSystemHearingPill) ?: return
        lastSnoozeAttemptMs = now
        val snoozed = runCatching {
            snoozeNotification(hit.key, SNOOZE_MS)
            true
        }.getOrDefault(false)
        if (!snoozed) {
            runCatching { cancelNotification(hit.key) }
        } else {
            OpenHearService.addLog("snoozed duplicate system hearing-aid Live Update pill")
        }
    }

    private fun isSystemHearingPill(sbn: StatusBarNotification): Boolean =
        sbn.packageName == SYSUI_PKG && sbn.tag == SYSUI_HEARING_TAG

    fun playPause(context: Context): Boolean = dispatch(context, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) { c ->
        val playing = c.playbackState?.state == android.media.session.PlaybackState.STATE_PLAYING
        if (playing) c.transportControls.pause() else c.transportControls.play()
    }

    fun next(context: Context): Boolean = dispatch(context, KeyEvent.KEYCODE_MEDIA_NEXT) {
        it.transportControls.skipToNext()
    }

    fun previous(context: Context): Boolean = dispatch(context, KeyEvent.KEYCODE_MEDIA_PREVIOUS) {
        it.transportControls.skipToPrevious()
    }

    private fun dispatch(
        context: Context,
        keyCode: Int,
        action: (android.media.session.MediaController) -> Unit,
    ): Boolean {
        val msm = getSystemService(MediaSessionManager::class.java)
        val ctrl = runCatching {
            msm.getActiveSessions(ComponentName(this, MediaBridgeService::class.java)).firstOrNull()
        }.getOrNull()
        if (ctrl != null) {
            action(ctrl)
            return true
        }
        return sendMediaKeyFallback(context, keyCode)
    }

    companion object {
        private const val SYSUI_PKG = "com.android.systemui"
        private const val SYSUI_HEARING_TAG = "HearingDeviceNotificationStartable"
        private const val SNOOZE_MS = 12 * 3_600_000L
        @Volatile private var lastSnoozeAttemptMs = 0L
        @Volatile var instance: MediaBridgeService? = null

        fun shouldSuppressSystemHearingPill(context: Context): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) return false
            val s = PreferencesStore.get(context).settings.value
            return s.liveUpdatePillEnabled && s.hideSystemHearingPill && OpenHearService.liveUpdatePromoted.value
        }

        fun syncSystemHearingPill(context: Context) {
            instance?.suppressSystemHearingPillIfNeeded()
        }

        fun sendMediaKeyFallback(context: Context, keyCode: Int): Boolean {
            val am = context.getSystemService(AudioManager::class.java) ?: return false
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
            return true
        }
    }
}

object HomeAssistantPublisher {
    fun publishSnapshot(context: Context, snapshot: WearStateSnapshot): Result<String> {
        val settings = PreferencesStore.get(context).settings.value
        val urlStr = settings.haWebhookUrl.trim()
        if (urlStr.isBlank()) return Result.failure(IllegalStateException("Webhook URL is empty"))
        val body = JSONObject().apply {
            put("source", "openhear")
            put("connected_count", snapshot.connectedCount)
            put("active_program", snapshot.activeProgramName)
            put("active_program_index", snapshot.activeProgramIndex)
            put("active_scene", snapshot.activeSceneName)
            put("active_scene_id", snapshot.activeSceneId)
            put("volume_step", snapshot.volumeStep)
            put("all_muted", snapshot.allMuted)
            put("left_battery", snapshot.left?.batteryPercent)
            put("left_charging", snapshot.left?.charging ?: false)
            put("left_linked", snapshot.left?.linked ?: false)
            put("left_rssi", snapshot.left?.rssi)
            put("right_battery", snapshot.right?.batteryPercent)
            put("right_charging", snapshot.right?.charging ?: false)
            put("right_linked", snapshot.right?.linked ?: false)
            put("right_rssi", snapshot.right?.rssi)
            put("stream_label", snapshot.streamLabel)
            put("updated_at_ms", snapshot.updatedAtMs)
        }.toString()
        return postJson(urlStr, body, settings.haBearerToken.trim().ifBlank { null })
    }

    fun fireButtonWebhook(context: Context, side: String, gesture: String): Result<String> {
        val urlStr = PreferencesStore.get(context).settings.value.buttonWebhookUrl.trim()
            .ifBlank { PreferencesStore.get(context).settings.value.haWebhookUrl.trim() }
        if (urlStr.isBlank()) return Result.failure(IllegalStateException("No webhook URL configured"))
        val body = JSONObject().apply {
            put("event", "hearing_aid_button")
            put("side", side)
            put("gesture", gesture)
            put("ts", System.currentTimeMillis())
        }.toString()
        return postJson(urlStr, body, PreferencesStore.get(context).settings.value.haBearerToken.trim().ifBlank { null })
    }

    private fun postJson(rawUrl: String, json: String, bearer: String?): Result<String> = runCatching {
        val normalized = if (rawUrl.startsWith("http://") || rawUrl.startsWith("https://")) rawUrl else "https://$rawUrl"
        val conn = (URL(normalized).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 5_000
            readTimeout = 5_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            if (!bearer.isNullOrBlank()) setRequestProperty("Authorization", "Bearer $bearer")
        }
        try {
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(json) }
            val code = conn.responseCode
            if (code in 200..299) "HTTP $code OK" else error("HTTP $code")
        } finally {
            conn.disconnect()
        }
    }
}

object LocationHelper {
    @SuppressLint("MissingPermission")
    suspend fun lastKnown(context: Context): Location? {
        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) return null
        return runCatching {
            LocationServices.getFusedLocationProviderClient(context).lastLocation.await()
        }.getOrNull()
    }

    fun currentWifiSsid(context: Context): String? {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return null
        val net = cm.activeNetwork ?: return null
        val caps = cm.getNetworkCapabilities(net) ?: return null
        if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return null
        val info = caps.transportInfo as? WifiInfo ?: return null
        val raw = info.ssid?.removePrefix("\"")?.removeSuffix("\"") ?: return null
        return raw.takeIf { it.isNotBlank() && it != "<unknown ssid>" }
    }
}

/**
 * Evaluates smart Favorite auto-switch rules (GPS geofence radius, Wi-Fi SSID, and time-of-day schedule)
 * with a cooldown so it never loops or fights manual adjustments.
 */
object AutomationEngine {
    private var lastTriggeredId: String? = null
    private var lastTriggeredAtMs: Long = 0L
    private const val COOLDOWN_MS = 10 * 60_000L

    suspend fun evaluate(context: Context, onAutoApplied: (FavoriteScene, String) -> Unit) {
        val settings = PreferencesStore.get(context).settings.value
        if (!settings.automationEnabled) return
        if (OpenHearService.connected.value == 0) return

        val candidates = FavoriteStore.get(context).favorites.value.filter { it.autoApply && it.hasTrigger() }
        if (candidates.isEmpty()) return

        val loc = LocationHelper.lastKnown(context)
        val ssid = LocationHelper.currentWifiSsid(context)
        val cal = Calendar.getInstance()
        val dayBit = 1 shl (cal.get(Calendar.DAY_OF_WEEK) - 1) // Sun = 1 -> bit 0
        val minuteOfDay = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)

        for (scene in candidates) {
            val reasons = mutableListOf<String>()
            var matched = false

            if (scene.wifiSsids.isNotEmpty() && ssid != null) {
                if (scene.wifiSsids.any { it.equals(ssid, ignoreCase = true) }) {
                    matched = true
                    reasons += "Wi-Fi: $ssid"
                }
            }
            if (scene.geofenceLat != null && scene.geofenceLng != null && loc != null) {
                val dist = FloatArray(1)
                Location.distanceBetween(loc.latitude, loc.longitude, scene.geofenceLat, scene.geofenceLng, dist)
                if (dist[0] <= scene.geofenceRadiusM) {
                    matched = true
                    reasons += scene.locationLabel.ifBlank { "Location (${dist[0].toInt()} m)" }
                }
            }
            if (scene.scheduleEnabled) {
                val dayOk = (scene.scheduleDaysMask and dayBit) != 0
                val timeOk = if (scene.scheduleStartMin <= scene.scheduleEndMin) {
                    minuteOfDay in scene.scheduleStartMin until scene.scheduleEndMin
                } else {
                    minuteOfDay >= scene.scheduleStartMin || minuteOfDay < scene.scheduleEndMin
                }
                if (dayOk && timeOk) {
                    matched = true
                    reasons += "Schedule"
                }
            }

            if (matched) {
                val now = System.currentTimeMillis()
                if (lastTriggeredId == scene.id && now - lastTriggeredAtMs < COOLDOWN_MS) return
                lastTriggeredId = scene.id
                lastTriggeredAtMs = now
                val reason = reasons.joinToString(" · ")
                OpenHearService.addLog("auto-scene \"${scene.name}\" triggered ($reason)")
                OpenHearService.send(Cmd.ApplyScene(scene))
                onAutoApplied(scene, reason)
                return
            }
        }
        // Reset so leaving and re-entering can fire again
        lastTriggeredId = null
    }
}
