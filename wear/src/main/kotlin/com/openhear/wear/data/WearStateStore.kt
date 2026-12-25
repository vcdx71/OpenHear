package com.openhear.wear.data

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.Wearable
import com.openhear.sync.FavoriteSyncItem
import com.openhear.sync.RssiUpdate
import com.openhear.sync.SyncPaths
import com.openhear.sync.WearCommand
import com.openhear.sync.WearStateSnapshot
import com.openhear.wear.complication.HearingAidBatteryComplicationService
import com.openhear.wear.complication.HearingAidProgramComplicationService
import com.openhear.wear.complication.HearingAidSceneComplicationService
import com.openhear.wear.widget.OpenHearAudioScenesWidget
import com.openhear.wear.widget.OpenHearWearWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

object WearStateStore {
    private const val PREFS = "openhear_wear_cache"
    private const val KEY_JSON = "last_snapshot"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _snapshot = MutableStateFlow<WearStateSnapshot?>(null)
    val snapshot: StateFlow<WearStateSnapshot?> = _snapshot

    private val _phoneReachable = MutableStateFlow(false)
    val phoneReachable: StateFlow<Boolean> = _phoneReachable

    private val _liveRssi = MutableStateFlow<RssiUpdate?>(null)
    val liveRssi: StateFlow<RssiUpdate?> = _liveRssi

    private val _localDemo = MutableStateFlow(false)
    val localDemo: StateFlow<Boolean> = _localDemo

    fun currentOrCached(context: Context): WearStateSnapshot? {
        _snapshot.value?.let { return it }
        val raw = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_JSON, null) ?: return null
        return WearStateSnapshot.decode(raw)?.also { _snapshot.value = it }
    }

    fun saveSnapshot(context: Context, snap: WearStateSnapshot) {
        _snapshot.value = snap
        _localDemo.value = false
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_JSON, snap.encode())
            .apply()
        refreshSurfaces(context)
    }

    fun updateRssi(update: RssiUpdate) {
        _liveRssi.value = update
        _snapshot.value?.let { cur ->
            _snapshot.value = cur.copy(
                left = cur.left?.copy(rssi = update.leftRssi ?: cur.left?.rssi),
                right = cur.right?.copy(rssi = update.rightRssi ?: cur.right?.rssi),
            )
        }
    }

    fun enableLocalPreview(context: Context) {
        _localDemo.value = true
        _snapshot.value = WearStateSnapshot.sampleDemo()
        refreshSurfaces(context)
    }

    fun refreshFromPhone(context: Context) {
        val app = context.applicationContext
        currentOrCached(app)
        scope.launch {
            runCatching {
                val nodes = Wearable.getNodeClient(app).connectedNodes.await()
                _phoneReachable.value = nodes.isNotEmpty()
                val items = Wearable.getDataClient(app)
                    .getDataItems(Uri.parse("wear://*${SyncPaths.STATE_ITEM}"))
                    .await()
                try {
                    val latest = items.firstOrNull()
                    if (latest != null) {
                        val json = DataMapItem.fromDataItem(latest).dataMap.getString(SyncPaths.STATE_KEY)
                        json?.let { WearStateSnapshot.decode(it) }?.let { saveSnapshot(app, it) }
                    }
                } finally {
                    items.release()
                }
                val mc = Wearable.getMessageClient(app)
                for (n in nodes) {
                    mc.sendMessage(n.id, SyncPaths.REQUEST_STATE, ByteArray(0)).await()
                }
            }.onFailure {
                Log.d("OpenHearWear", "refreshFromPhone: ${it.message}")
            }
        }
    }

    fun sendCommand(context: Context, cmd: WearCommand) {
        if (_localDemo.value) {
            applyLocalPreviewCommand(context, cmd)
            return
        }
        val app = context.applicationContext
        scope.launch { sendCommandBlocking(app, cmd) }
    }

    suspend fun sendCommandBlocking(context: Context, cmd: WearCommand) {
        if (_localDemo.value) {
            applyLocalPreviewCommand(context, cmd)
            return
        }
        val app = context.applicationContext
        runCatching {
            val nodes = Wearable.getNodeClient(app).connectedNodes.await()
            _phoneReachable.value = nodes.isNotEmpty()
            val payload = cmd.encode()
            val mc = Wearable.getMessageClient(app)
            for (n in nodes) {
                mc.sendMessage(n.id, SyncPaths.CMD_MESSAGE, payload).await()
            }
        }.onFailure {
            Log.w("OpenHearWear", "sendCommand ${cmd.type} failed: ${it.message}")
        }
    }

    fun optimisticSelectScene(context: Context, scene: FavoriteSyncItem) {
        val cur = currentOrCached(context) ?: return
        val updated = cur.copy(
            activeSceneId = scene.id,
            activeSceneName = scene.name,
            activeSceneIconKey = scene.iconKey,
            activeSceneColorIndex = scene.colorIndex,
            activeSceneColorArgb = scene.colorArgb,
            activeProgramName = scene.programName ?: cur.activeProgramName,
        )
        persistOptimistic(context, updated)
    }

    fun optimisticSelectProgram(context: Context, programIndex: Int, programName: String) {
        val cur = currentOrCached(context) ?: return
        val updated = cur.copy(
            activeProgramIndex = programIndex,
            activeProgramName = programName,
            activeSceneId = null,
            activeSceneName = null,
        )
        persistOptimistic(context, updated)
    }

    fun optimisticSetMediaRouting(context: Context, toAids: Boolean) {
        val cur = currentOrCached(context) ?: return
        persistOptimistic(context, cur.copy(mediaRoutingToAids = toAids))
    }

    fun optimisticSetCallRouting(context: Context, toAids: Boolean) {
        val cur = currentOrCached(context) ?: return
        persistOptimistic(context, cur.copy(callRoutingToAids = toAids))
    }

    private fun persistOptimistic(context: Context, updated: WearStateSnapshot) {
        _snapshot.value = updated
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_JSON, updated.encode())
            .apply()
        refreshSurfaces(context)
    }

    private fun applyLocalPreviewCommand(context: Context, cmd: WearCommand) {
        val cur = _snapshot.value ?: WearStateSnapshot.sampleDemo()
        val next = when (cmd.type) {
            WearCommand.SET_VOLUME_STEP -> {
                val st = (cmd.intArg ?: cur.volumeStep).coerceIn(1, 13)
                when (cmd.side) {
                    "LEFT" -> cur.copy(left = cur.left?.copy(volumeStep = st, muted = false))
                    "RIGHT" -> cur.copy(right = cur.right?.copy(volumeStep = st, muted = false))
                    else -> cur.copy(
                        volumeStep = st,
                        allMuted = false,
                        left = cur.left?.copy(volumeStep = st, muted = false),
                        right = cur.right?.copy(volumeStep = st, muted = false),
                    )
                }
            }
            WearCommand.STEP_VOLUME -> {
                val d = cmd.intArg ?: 0
                val st = (cur.volumeStep + d).coerceIn(1, 13)
                cur.copy(
                    volumeStep = st,
                    allMuted = false,
                    left = cur.left?.copy(volumeStep = st, muted = false),
                    right = cur.right?.copy(volumeStep = st, muted = false),
                )
            }
            WearCommand.TOGGLE_MUTE -> {
                val m = cmd.boolArg ?: !cur.allMuted
                cur.copy(
                    allMuted = m,
                    left = cur.left?.copy(muted = m),
                    right = cur.right?.copy(muted = m),
                )
            }
            WearCommand.SELECT_PROGRAM -> {
                val p = cur.programs.firstOrNull { it.index == cmd.intArg }
                if (p != null) cur.copy(activeProgramIndex = p.index, activeProgramName = p.name) else cur
            }
            WearCommand.NEXT_PROGRAM -> {
                val list = cur.programs
                if (list.isEmpty()) cur else {
                    val i = list.indexOfFirst { it.index == cur.activeProgramIndex }.coerceAtLeast(0)
                    val p = list[(i + 1) % list.size]
                    cur.copy(activeProgramIndex = p.index, activeProgramName = p.name)
                }
            }
            WearCommand.APPLY_FAVORITE -> {
                val f = cur.favorites.firstOrNull { it.id == cmd.strArg }
                if (f != null) cur.copy(
                    activeSceneId = f.id,
                    activeSceneName = f.name,
                    activeSceneIconKey = f.iconKey,
                    activeSceneColorIndex = f.colorIndex,
                    activeSceneColorArgb = f.colorArgb,
                    activeProgramName = f.programName ?: cur.activeProgramName,
                ) else cur
            }
            WearCommand.CYCLE_SCENE -> {
                val list = cur.quickScenes()
                if (list.isEmpty()) cur else {
                    val i = list.indexOfFirst { it.id == cur.activeSceneId }
                    val f = list[if (i >= 0) (i + 1) % list.size else 0]
                    cur.copy(
                        activeSceneId = f.id,
                        activeSceneName = f.name,
                        activeSceneIconKey = f.iconKey,
                        activeSceneColorIndex = f.colorIndex,
                        activeSceneColorArgb = f.colorArgb,
                        activeProgramName = f.programName ?: cur.activeProgramName,
                    )
                }
            }
            WearCommand.TOGGLE_PRESET -> {
                val s = cur.sound ?: return
                val nextActive = if (s.activePreset == cmd.strArg) null else cmd.strArg
                cur.copy(sound = s.copy(activePreset = nextActive, canReset = true))
            }
            WearCommand.SET_EQ -> {
                val s = cur.sound ?: return
                cur.copy(
                    sound = s.copy(
                        bass = (cmd.intArg ?: s.bass).coerceIn(-6, 6),
                        middle = (cmd.intArg2 ?: s.middle).coerceIn(-6, 6),
                        treble = (cmd.intArg3 ?: s.treble).coerceIn(-6, 6),
                        activePreset = null,
                        canReset = true,
                    ),
                )
            }
            WearCommand.RESET_SOUND -> {
                val s = cur.sound ?: return
                cur.copy(sound = s.copy(bass = 0, middle = 0, treble = 0, activePreset = null, canReset = false))
            }
            WearCommand.SET_MEDIA_ROUTING -> {
                cur.copy(mediaRoutingToAids = cmd.boolArg ?: !cur.mediaRoutingToAids)
            }
            WearCommand.SET_CALL_ROUTING -> {
                cur.copy(callRoutingToAids = cmd.boolArg ?: !cur.callRoutingToAids)
            }
            else -> cur
        }
        _snapshot.value = next.copy(updatedAtMs = System.currentTimeMillis())
        refreshSurfaces(context)
    }

    fun refreshSurfaces(context: Context) {
        val app = context.applicationContext
        scope.launch {
            runCatching { OpenHearWearWidget().triggerUpdateAll(app) }
            runCatching { OpenHearAudioScenesWidget().triggerUpdateAll(app) }
            runCatching {
                ComplicationDataSourceUpdateRequester.create(
                    app,
                    ComponentName(app, HearingAidBatteryComplicationService::class.java),
                ).requestUpdateAll()
            }
            runCatching {
                ComplicationDataSourceUpdateRequester.create(
                    app,
                    ComponentName(app, HearingAidProgramComplicationService::class.java),
                ).requestUpdateAll()
            }
            runCatching {
                ComplicationDataSourceUpdateRequester.create(
                    app,
                    ComponentName(app, HearingAidSceneComplicationService::class.java),
                ).requestUpdateAll()
            }
        }
    }
}
