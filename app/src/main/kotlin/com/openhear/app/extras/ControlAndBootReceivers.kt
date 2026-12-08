package com.openhear.app.extras

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Binder
import androidx.core.content.ContextCompat
import com.openhear.app.data.FavoriteStore
import com.openhear.app.data.PreferencesStore
import com.openhear.app.service.Cmd
import com.openhear.app.service.OpenHearService
import com.openhear.protocol.Eq
import com.openhear.protocol.SoundPresets
import com.openhear.protocol.StreamVolume

/**
 * Handles notification actions, home screen widget buttons, and (when enabled in Setup)
 * external automation broadcast intents from Tasker, Automate, or ADB.
 */
class ControlReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val prefs = PreferencesStore.get(context)
        val sameApp = Binder.getCallingUid() == context.applicationInfo.uid
        if (!sameApp && !prefs.settings.value.externalIntentsEnabled) {
            OpenHearService.addLog("blocked external intent $action (enable in Setup -> Tasker API)")
            return
        }

        val activeProgram = OpenHearService.ui.value.values.firstNotNullOfOrNull { it.program } ?: 0
        when (action) {
            ACTION_TOGGLE_MUTE -> OpenHearService.send(Cmd.Mute())
            ACTION_MUTE -> OpenHearService.send(Cmd.Mute(on = true))
            ACTION_UNMUTE -> OpenHearService.send(Cmd.Mute(on = false))
            ACTION_VOLUME_UP -> OpenHearService.send(Cmd.VolumeAll(+1))
            ACTION_VOLUME_DOWN -> OpenHearService.send(Cmd.VolumeAll(-1))
            ACTION_SET_VOLUME -> {
                val step = intent.getIntExtra("step", -1)
                if (step in 1..StreamVolume.STEPS) {
                    OpenHearService.send(Cmd.SetVolumeStepAll(step))
                }
            }
            ACTION_SET_PROGRAM -> {
                val idx = intent.getIntExtra("index", -1)
                if (idx >= 0) OpenHearService.send(Cmd.SelectProgramAll(idx))
            }
            ACTION_NEXT_PROGRAM -> OpenHearService.send(Cmd.NextProgram)
            ACTION_APPLY_SCENE -> {
                val store = FavoriteStore.get(context)
                val id = intent.getStringExtra("id")
                val name = intent.getStringExtra("name")
                val scene = (id?.let(store::byId) ?: name?.let(store::byName)) ?: return
                OpenHearService.send(Cmd.ApplyScene(scene))
            }
            ACTION_CYCLE_SCENE -> {
                val all = FavoriteStore.get(context).favorites.value
                val list = prefs.settings.value.pillScenes(all)
                if (list.isNotEmpty()) {
                    val curId = OpenHearService.activeSceneId.value
                    val curIdx = list.indexOfFirst { it.id == curId }
                    val nextIdx = if (curIdx >= 0) (curIdx + 1) % list.size else cycleIndex++ % list.size
                    OpenHearService.send(Cmd.ApplyScene(list[nextIdx]))
                }
            }
            ACTION_TOGGLE_PRESET -> {
                val raw = intent.getStringExtra("preset") ?: SoundPresets.Kind.SPEECH_CLARITY.name
                val kind = runCatching { SoundPresets.Kind.valueOf(raw.uppercase()) }.getOrNull() ?: return
                OpenHearService.send(Cmd.SoundPreset(activeProgram, kind))
            }
            ACTION_SET_EQ -> {
                val b = intent.getIntExtra("bass", 0)
                val m = intent.getIntExtra("middle", 0)
                val t = intent.getIntExtra("treble", 0)
                OpenHearService.send(Cmd.SoundEq(activeProgram, Eq(b, m, t)))
            }
            ACTION_RESET_SOUND -> OpenHearService.send(Cmd.SoundReset(activeProgram))
            ACTION_RECONNECT -> OpenHearService.kickReconnect(force = true)
            ACTION_TOGGLE_LIVE_LISTEN -> LiveListenEngine.toggle(context)
            ACTION_CHIRP -> {
                val side = com.openhear.protocol.Side.of(intent.getStringExtra("side"))
                val repeat = intent.getIntExtra("repeat", 1).coerceIn(1, 5)
                OpenHearService.send(Cmd.Chirp(side, repeat))
            }
        }
    }

    companion object {
        @Volatile private var cycleIndex = 0
        const val ACTION_TOGGLE_MUTE = "com.openhear.app.ACTION_TOGGLE_MUTE"
        const val ACTION_MUTE = "com.openhear.app.ACTION_MUTE"
        const val ACTION_UNMUTE = "com.openhear.app.ACTION_UNMUTE"
        const val ACTION_VOLUME_UP = "com.openhear.app.ACTION_VOLUME_UP"
        const val ACTION_VOLUME_DOWN = "com.openhear.app.ACTION_VOLUME_DOWN"
        const val ACTION_SET_VOLUME = "com.openhear.app.ACTION_SET_VOLUME"
        const val ACTION_SET_PROGRAM = "com.openhear.app.ACTION_SET_PROGRAM"
        const val ACTION_NEXT_PROGRAM = "com.openhear.app.ACTION_NEXT_PROGRAM"
        const val ACTION_APPLY_SCENE = "com.openhear.app.ACTION_APPLY_SCENE"
        const val ACTION_CYCLE_SCENE = "com.openhear.app.ACTION_CYCLE_SCENE"
        const val ACTION_TOGGLE_PRESET = "com.openhear.app.ACTION_TOGGLE_PRESET"
        const val ACTION_SET_EQ = "com.openhear.app.ACTION_SET_EQ"
        const val ACTION_RESET_SOUND = "com.openhear.app.ACTION_RESET_SOUND"
        const val ACTION_RECONNECT = "com.openhear.app.ACTION_RECONNECT"
        const val ACTION_TOGGLE_LIVE_LISTEN = "com.openhear.app.ACTION_TOGGLE_LIVE_LISTEN"
        const val ACTION_CHIRP = "com.openhear.app.ACTION_CHIRP"
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            val ok = ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
                PackageManager.PERMISSION_GRANTED
            if (ok) OpenHearService.start(context)
        }
    }
}
