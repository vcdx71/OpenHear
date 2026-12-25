package com.openhear.app.extras

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.openhear.app.data.PreferencesStore
import com.openhear.app.service.AudioRoutingController
import com.openhear.app.service.Cmd
import com.openhear.app.service.OpenHearService
import com.openhear.app.service.RoutingChannel
import com.openhear.app.service.ShizukuBridgeStatus
import com.openhear.protocol.SoundPresets

/** Quick Settings tile: instant mute / unmute both hearing aids. */
class MuteTileService : TileService() {
    override fun onStartListening() {
        refresh()
    }

    override fun onClick() {
        OpenHearService.send(Cmd.Mute())
        refresh(optimisticToggle = true)
    }

    private fun refresh(optimisticToggle: Boolean = false) {
        val t = qsTile ?: return
        val vols = OpenHearService.ui.value.values.mapNotNull { it.volume }
        if (vols.isEmpty()) {
            t.state = Tile.STATE_UNAVAILABLE
            t.label = "Hearing Aids"
            t.subtitle = "Disconnected"
        } else {
            val currentlyMuted = vols.all { it == 0 }
            val muted = if (optimisticToggle) !currentlyMuted else currentlyMuted
            t.state = if (muted) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            t.label = if (muted) "Aids Muted" else "Mute Aids"
            t.subtitle = if (muted) "Tap to unmute" else "Active"
        }
        t.updateTile()
    }
}

/** Quick Settings tile: displays current program & taps to cycle to next. */
class ProgramTileService : TileService() {
    override fun onStartListening() = refresh()

    override fun onClick() {
        OpenHearService.send(Cmd.NextProgram)
        refresh()
    }

    private fun refresh() {
        val t = qsTile ?: return
        val lead = OpenHearService.ui.value.values.firstOrNull()
        val p = lead?.program
        if (p == null) {
            t.state = Tile.STATE_UNAVAILABLE
            t.label = "Aid Program"
            t.subtitle = "Disconnected"
        } else {
            val name = PreferencesStore.get(this).displayProgramName(p, lead.programName)
            t.state = Tile.STATE_ACTIVE
            t.label = name
            t.subtitle = "Tap for next"
        }
        t.updateTile()
    }
}

/** Quick Settings tile: toggles Speech Clarity / Speech Focus preset. */
class SpeechFocusTileService : TileService() {
    override fun onStartListening() = refresh()

    override fun onClick() {
        val s = OpenHearService.ui.value.values.firstNotNullOfOrNull { it.sound } ?: return
        val kind = when {
            SoundPresets.Kind.SPEECH_FOCUS in s.presets -> SoundPresets.Kind.SPEECH_FOCUS
            SoundPresets.Kind.SPEECH_CLARITY in s.presets -> SoundPresets.Kind.SPEECH_CLARITY
            else -> SoundPresets.Kind.NOISE_FILTER
        }
        OpenHearService.send(Cmd.SoundPreset(s.program, kind))
        refresh()
    }

    private fun refresh() {
        val t = qsTile ?: return
        val s = OpenHearService.ui.value.values.firstNotNullOfOrNull { it.sound }
        if (s == null || s.presets.isEmpty()) {
            t.state = Tile.STATE_UNAVAILABLE
            t.label = "Speech Clarity"
            t.subtitle = "Unavailable"
        } else {
            val active = s.active in setOf(SoundPresets.Kind.SPEECH_CLARITY, SoundPresets.Kind.SPEECH_FOCUS)
            t.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            t.label = "Speech Clarity"
            t.subtitle = if (active) "On" else "Off"
        }
        t.updateTile()
    }
}

/** Shared Quick Settings tile base for Media Audio and Phone Calls hearing-aid routing. */
abstract class BaseAudioRoutingTileService(
    private val channel: RoutingChannel,
    private val requestCode: Int,
) : TileService() {

    override fun onStartListening() {
        AudioRoutingController.ensureStarted(this)
        refresh()
    }

    override fun onClick() {
        AudioRoutingController.ensureStarted(this)
        val st = AudioRoutingController.state.value
        when {
            st.canToggleDirectly -> {
                refresh(optimisticToggle = true)
                AudioRoutingController.toggleChannelAsync(this, channel) {
                    refresh()
                }
            }
            st.shizuku == ShizukuBridgeStatus.PermissionRequired -> {
                AudioRoutingController.requestShizukuPermission(this)
            }
            else -> {
                val primary = AudioRoutingController.systemHearingSettingsIntent()
                val intent = if (primary.resolveActivity(packageManager) != null) {
                    primary
                } else {
                    Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    val pi = PendingIntent.getActivity(
                        this,
                        requestCode,
                        intent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    )
                    runCatching { startActivityAndCollapse(pi) }
                } else {
                    @Suppress("DEPRECATION")
                    runCatching { startActivityAndCollapse(intent) }
                }
            }
        }
    }

    private fun refresh(optimisticToggle: Boolean = false) {
        val t = qsTile ?: return
        val st = AudioRoutingController.state.value
        val stateKnown = st.stateKnown || st.canToggleDirectly
        t.label = channel.label
        if (!stateKnown) {
            t.state = Tile.STATE_INACTIVE
            t.subtitle = "Open settings"
        } else {
            val enabled = if (optimisticToggle) !st.isEnabled(channel) else st.isEnabled(channel)
            t.state = if (enabled) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            t.subtitle = if (enabled) "Hearing aids" else channel.offDestinationLabel
        }
        t.updateTile()
    }
}

/** Quick Settings tile: toggle Media audio routing between hearing aids and phone speaker. */
class MediaAudioTileService : BaseAudioRoutingTileService(RoutingChannel.MEDIA, requestCode = 9301)

/** Quick Settings tile: toggle Phone calls routing between hearing aids and phone. */
class PhoneCallsTileService : BaseAudioRoutingTileService(RoutingChannel.CALLS, requestCode = 9302)
