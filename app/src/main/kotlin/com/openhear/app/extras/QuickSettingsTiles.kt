package com.openhear.app.extras

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.openhear.app.data.PreferencesStore
import com.openhear.app.service.Cmd
import com.openhear.app.service.OpenHearService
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
