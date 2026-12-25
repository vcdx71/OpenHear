package com.openhear.app.service

import android.content.Context
import android.util.Log
import androidx.compose.ui.graphics.toArgb
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import com.openhear.app.data.FavoriteStore
import com.openhear.app.data.PreferencesStore
import com.openhear.app.data.TelemetryDb
import com.openhear.app.extras.LiveListenEngine
import com.openhear.app.ui.theme.OpenHearColors
import com.openhear.protocol.BatteryEstimator
import com.openhear.protocol.Eq
import com.openhear.protocol.Frames
import com.openhear.protocol.MixInButtons
import com.openhear.protocol.ProgramNames
import com.openhear.protocol.Side
import com.openhear.protocol.SoundEnhancer
import com.openhear.protocol.SoundPresets
import com.openhear.protocol.StreamRules
import com.openhear.protocol.StreamVolume
import com.openhear.sync.AidSyncState
import com.openhear.sync.EnhancerSyncControl
import com.openhear.sync.EnhancerSyncOption
import com.openhear.sync.FavoriteSyncItem
import com.openhear.sync.ProgramSyncItem
import com.openhear.sync.RssiUpdate
import com.openhear.sync.SoundSyncState
import com.openhear.sync.SyncPaths
import com.openhear.sync.TinnitusSyncState
import com.openhear.sync.WearCommand
import com.openhear.sync.WearStateSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.tasks.await

data class WatchNodeInfo(val id: String, val name: String, val nearby: Boolean)

object WearSyncBridge {
    val connectedWatches = MutableStateFlow<List<WatchNodeInfo>>(emptyList())
    val lastSyncedAtMs = MutableStateFlow(0L)
    val lastPongAtMs = MutableStateFlow(0L)
    val rssiPulseRequested = MutableStateFlow(false)

    fun buildSnapshot(context: Context): WearStateSnapshot {
        val prefs = PreferencesStore.get(context)
        val settings = prefs.settings.value
        val favs = FavoriteStore.get(context).favorites.value
        val lastSeen = runCatching { TelemetryDb.get(context).allLastSeen() }.getOrDefault(emptyMap())
        val uiMap = OpenHearService.ui.value
        val linksMap = OpenHearService.links.value
        val infoMap = OpenHearService.info.value
        val sidesMap = OpenHearService.sides.value

        val allAddresses = (linksMap.keys + uiMap.keys).distinct()
        fun aidFor(target: Side): AidSyncState? {
            val addr = allAddresses.firstOrNull { (sidesMap[it] ?: prefs.sideOf(it)) == target } ?: return null
            val st = uiMap[addr]
            val link = linksMap[addr]
            val inf = infoMap[addr]
            val pct = BatteryEstimator.resolvePercent(st?.batteryExact, st?.batteryCoarse)
            val vol = st?.volume
            return AidSyncState(
                address = addr,
                side = target.name,
                linked = link?.phase == LinkPhase.LINKED,
                phase = link?.phase?.name ?: "OFFLINE",
                batteryPercent = pct ?: lastSeen[addr.uppercase()]?.batteryPercent,
                batteryCoarse = st?.batteryCoarse,
                batteryExact = st?.batteryExact != null,
                charging = Frames.isCharging(st?.hiState),
                inCharger = Frames.isInCharger(st?.hiState),
                batteryFull = Frames.isBatteryFull(st?.hiState),
                estimatedHoursLeft = st?.estimatedHoursLeft,
                volumeRaw = vol,
                volumeStep = vol?.let { StreamVolume.step(it) },
                startStep = st?.micDefault?.let { StreamVolume.step(it) },
                muted = vol == 0,
                rssi = st?.rssi,
                model = inf?.model ?: lastSeen[addr.uppercase()]?.model,
                firmware = inf?.firmware ?: lastSeen[addr.uppercase()]?.firmware,
                protocolLabel = inf?.protocolLabel ?: lastSeen[addr.uppercase()]?.protocolLabel,
                readOnly = inf?.readOnly == true,
                cros = inf?.cros == true,
                receiverError = st?.receiver?.error == true && inf?.cros != true,
                receiverSummary = st?.receiver?.summary(),
                lastSeenMs = lastSeen[addr.uppercase()]?.timestampMs,
            )
        }

        val left = aidFor(Side.LEFT)
        val right = aidFor(Side.RIGHT)
        val leadEntry = uiMap.entries.firstOrNull { infoMap[it.key]?.cros != true } ?: uiMap.entries.firstOrNull()
        val lead = leadEntry?.value
        val activeIdx = lead?.program
        val programs = lead?.programs.orEmpty().map { (idx, rawName) ->
            val env = lead?.environments?.getOrNull(idx)
            val cat = lead?.programCategories?.get(idx)
            val isTsg = lead?.tinnitusPrograms?.contains(idx) == true
            ProgramSyncItem(
                index = idx,
                name = prefs.displayProgramName(idx, rawName),
                iconKey = settings.customProgramIcons[idx] ?: ProgramNames.iconKeyFor(env, cat, isTsg),
                isTinnitus = isTsg,
            )
        }
        val activeName = activeIdx?.let { idx ->
            programs.firstOrNull { it.index == idx }?.name ?: prefs.displayProgramName(idx, lead.programName)
        } ?: "—"

        val volumes = uiMap.values.mapNotNull { it.volume }
        val avgStep = volumes.filter { it > 0 }.takeIf { it.isNotEmpty() }
            ?.map { StreamVolume.step(it) }?.average()?.toInt()
            ?: lead?.micDefault?.let { StreamVolume.step(it) }
            ?: 9

        val showStream = lead != null && StreamControl.streamShownFor(lead)
        val surroundings = lead != null && StreamControl.surroundingsFor(lead)
        val sound = lead?.sound?.let { s ->
            SoundSyncState(
                program = s.program,
                bass = s.eq.bass,
                middle = s.eq.middle,
                treble = s.eq.treble,
                presets = s.presets.map { it.name },
                activePreset = s.active?.name,
                canReset = s.canReset,
                busy = s.busy,
                mixInButtons = s.mixIn.map { it.name },
                activeMixIn = s.activeMixIn?.name,
                enhancer = s.enhancer.map { c ->
                    EnhancerSyncControl(
                        control = c.control.name,
                        label = c.control.label,
                        selectedPosition = c.selected?.name,
                        selectedLabel = c.selected?.label,
                        positions = c.positions.map { p -> EnhancerSyncOption(p.name, p.label) },
                    )
                },
                tinnitus = s.tinnitus?.let { t ->
                    TinnitusSyncState(
                        showVariation = t.showVariation,
                        variation = t.variation,
                        showNature = t.showNature,
                        nature = t.nature,
                        showRange = t.showRange,
                        highPass = t.highPass,
                        lowPass = t.lowPass,
                        levelStep = lead.streamAttenuation?.let { StreamVolume.step(it) },
                        muted = lead.streamAttenuation == 0,
                    )
                },
            )
        }

        fun sceneColorArgb(colorIndex: Int): Long {
            val palette = OpenHearColors.ScenePalette
            val c = palette[colorIndex.mod(palette.size)]
            return c.toArgb().toLong() and 0xFFFF_FFFFL
        }
        val activeScene = OpenHearService.activeSceneId.value?.let { id -> favs.firstOrNull { it.id == id } }
        AudioRoutingController.ensureStarted(context)
        val routing = AudioRoutingController.state.value

        return WearStateSnapshot(
            left = left,
            right = right,
            connectedCount = OpenHearService.connected.value,
            linkedVolume = settings.linkedVolume,
            volumeStep = avgStep,
            startStep = lead?.micDefault?.let { StreamVolume.step(it) },
            allMuted = volumes.isNotEmpty() && volumes.all { it == 0 },
            activeProgramIndex = activeIdx,
            activeProgramName = activeName,
            programs = programs,
            favorites = favs.take(16).map { f ->
                FavoriteSyncItem(
                    id = f.id,
                    name = f.name,
                    iconKey = f.iconKey,
                    programName = f.programLabel,
                    colorIndex = f.colorIndex,
                    colorArgb = sceneColorArgb(f.colorIndex),
                    pinned = f.pinned,
                )
            },
            activeSceneId = activeScene?.id,
            activeSceneName = activeScene?.name,
            activeSceneIconKey = activeScene?.iconKey,
            activeSceneColorIndex = activeScene?.colorIndex ?: 0,
            activeSceneColorArgb = activeScene?.let { sceneColorArgb(it.colorIndex) },
            quickSceneIds = settings.liveUpdateSceneIds,
            sound = sound,
            streamLabel = StreamRules.label(lead?.streamType, lead?.streamStatus),
            showStreamVolume = showStream,
            streamStep = lead?.streamAttenuation?.let { StreamVolume.step(it) },
            streamMuted = lead?.streamAttenuation == 0,
            surroundingsMode = surroundings,
            takenOver = linksMap.values.any { it.phase == LinkPhase.TAKEN_OVER },
            demoMode = settings.demoMode,
            liveListenActive = LiveListenEngine.running.value,
            mediaRoutingToAids = routing.mediaToAids,
            callRoutingToAids = routing.callsToAids,
            routingControlAvailable = routing.canToggleDirectly,
            updatedAtMs = System.currentTimeMillis(),
        )
    }

    suspend fun refreshNodes(context: Context) {
        runCatching {
            val nodes = Wearable.getNodeClient(context).connectedNodes.await()
            connectedWatches.value = nodes.map { WatchNodeInfo(it.id, it.displayName, it.isNearby) }
        }
    }

    suspend fun pushState(context: Context) {
        runCatching {
            val snapshot = buildSnapshot(context)
            val req = PutDataMapRequest.create(SyncPaths.STATE_ITEM).apply {
                dataMap.putString(SyncPaths.STATE_KEY, snapshot.encode())
                dataMap.putLong("ts", snapshot.updatedAtMs)
            }.asPutDataRequest().setUrgent()
            Wearable.getDataClient(context).putDataItem(req).await()
            lastSyncedAtMs.value = System.currentTimeMillis()
        }.onFailure {
            Log.d("OpenHearWear", "pushState skipped: ${it.message}")
        }
    }

    suspend fun pushRssi(context: Context, leftRssi: Int?, rightRssi: Int?) {
        runCatching {
            val nodes = Wearable.getNodeClient(context).connectedNodes.await()
            val payload = RssiUpdate(leftRssi, rightRssi, System.currentTimeMillis()).encode()
            val mc = Wearable.getMessageClient(context)
            for (n in nodes) {
                mc.sendMessage(n.id, SyncPaths.RSSI_MESSAGE, payload).await()
            }
        }
    }

    suspend fun sendPing(context: Context): Int {
        return runCatching {
            val nodes = Wearable.getNodeClient(context).connectedNodes.await()
            connectedWatches.value = nodes.map { WatchNodeInfo(it.id, it.displayName, it.isNearby) }
            val mc = Wearable.getMessageClient(context)
            for (n in nodes) {
                mc.sendMessage(n.id, SyncPaths.PING, "ping".toByteArray()).await()
            }
            pushState(context)
            nodes.size
        }.getOrDefault(0)
    }

    fun dispatchWatchCommand(context: Context, cmd: WearCommand) {
        val prefs = PreferencesStore.get(context)
        fun addressFor(sideName: String?): String? {
            val side = Side.of(sideName) ?: return null
            return OpenHearService.sides.value.entries.firstOrNull { it.value == side }?.key
                ?: OpenHearService.ui.value.keys.firstOrNull { prefs.sideOf(it) == side }
        }
        val activeProgram = OpenHearService.ui.value.values.firstNotNullOfOrNull { it.program } ?: 0
        when (cmd.type) {
            WearCommand.STEP_VOLUME -> {
                val delta = cmd.intArg ?: 0
                val addr = addressFor(cmd.side)
                if (addr != null) {
                    val st = OpenHearService.ui.value[addr]
                    val cur = st?.volume ?: 170
                    val next = StreamVolume.stepped(cur, delta, st?.micDefault)
                    OpenHearService.send(Cmd.SetVolume(addr, next))
                } else {
                    OpenHearService.send(Cmd.VolumeAll(delta))
                }
            }
            WearCommand.SET_VOLUME_STEP -> {
                val step = (cmd.intArg ?: 9).coerceIn(1, StreamVolume.STEPS)
                val addr = addressFor(cmd.side)
                if (addr != null) {
                    val st = OpenHearService.ui.value[addr]
                    val d = st?.micDefault
                    val att = if (d != null && StreamVolume.step(d) == step) d else StreamVolume.attenuationOf(step)
                    OpenHearService.send(Cmd.SetVolume(addr, att))
                } else {
                    OpenHearService.send(Cmd.SetVolumeStepAll(step))
                }
            }
            WearCommand.TOGGLE_MUTE -> {
                OpenHearService.send(Cmd.Mute(address = addressFor(cmd.side), on = cmd.boolArg))
            }
            WearCommand.SELECT_PROGRAM -> {
                cmd.intArg?.let { OpenHearService.send(Cmd.SelectProgramAll(it)) }
            }
            WearCommand.NEXT_PROGRAM -> {
                OpenHearService.send(Cmd.NextProgram)
            }
            WearCommand.APPLY_FAVORITE -> {
                val fav = cmd.strArg?.let { FavoriteStore.get(context).byId(it) } ?: return
                OpenHearService.send(Cmd.ApplyScene(fav))
            }
            WearCommand.CYCLE_SCENE -> {
                val all = FavoriteStore.get(context).favorites.value
                val list = prefs.settings.value.pillScenes(all)
                if (list.isNotEmpty()) {
                    val curId = OpenHearService.activeSceneId.value
                    val curIdx = list.indexOfFirst { it.id == curId }
                    val next = list[if (curIdx >= 0) (curIdx + 1) % list.size else 0]
                    OpenHearService.send(Cmd.ApplyScene(next))
                }
            }
            WearCommand.TOGGLE_PRESET -> {
                val kind = cmd.strArg?.let { runCatching { SoundPresets.Kind.valueOf(it) }.getOrNull() } ?: return
                OpenHearService.send(Cmd.SoundPreset(activeProgram, kind))
            }
            WearCommand.SET_EQ -> {
                val b = cmd.intArg ?: 0
                val m = cmd.intArg2 ?: 0
                val t = cmd.intArg3 ?: 0
                OpenHearService.send(Cmd.SoundEq(activeProgram, Eq(b, m, t)))
            }
            WearCommand.RESET_SOUND -> {
                OpenHearService.send(Cmd.SoundReset(activeProgram))
            }
            WearCommand.SET_ENHANCER -> {
                val pos = cmd.strArg?.let { runCatching { SoundEnhancer.Position.valueOf(it) }.getOrNull() } ?: return
                OpenHearService.send(Cmd.SoundFeature(activeProgram, pos))
            }
            WearCommand.SET_TINNITUS -> {
                val value = cmd.intArg ?: return
                val change = when (cmd.strArg) {
                    "variation" -> TinnitusChange.Variation(value)
                    "nature" -> TinnitusChange.Nature(value)
                    "high_pass" -> TinnitusChange.HighPass(value)
                    "low_pass" -> TinnitusChange.LowPass(value)
                    "level_step" -> {
                        OpenHearService.send(Cmd.StreamLevel(StreamVolume.attenuationOf(value), tinnitus = true))
                        return
                    }
                    "mute" -> {
                        OpenHearService.send(Cmd.StreamMute(value != 0, tinnitus = true))
                        return
                    }
                    else -> return
                }
                OpenHearService.send(Cmd.TinnitusSet(activeProgram, change))
            }
            WearCommand.SET_STREAM_STEP -> {
                val step = (cmd.intArg ?: 9).coerceIn(1, StreamVolume.STEPS)
                OpenHearService.send(Cmd.StreamLevel(StreamVolume.attenuationOf(step), tinnitus = false))
            }
            WearCommand.TOGGLE_STREAM_MUTE -> {
                val curMuted = OpenHearService.ui.value.values.firstOrNull()?.streamAttenuation == 0
                OpenHearService.send(Cmd.StreamMute(cmd.boolArg ?: !curMuted, tinnitus = false))
            }
            WearCommand.TOGGLE_MIX_IN -> {
                val kind = cmd.strArg?.let { runCatching { MixInButtons.Kind.valueOf(it) }.getOrNull() } ?: return
                OpenHearService.send(Cmd.MixIn(kind))
            }
            WearCommand.RSSI_PULSE -> {
                rssiPulseRequested.value = cmd.boolArg == true
            }
            WearCommand.RECONNECT -> OpenHearService.kickReconnect(force = true)
            WearCommand.TAKE_BACK -> OpenHearService.takeBack.tryEmit(Unit)
            WearCommand.TOGGLE_LIVE_LISTEN -> LiveListenEngine.toggle(context)
            WearCommand.CHIRP -> OpenHearService.send(Cmd.Chirp(Side.of(cmd.side), (cmd.intArg ?: 2).coerceIn(1, 5)))
            WearCommand.SET_MEDIA_ROUTING -> {
                val desired = cmd.boolArg
                if (desired == null) {
                    AudioRoutingController.toggleChannelAsync(context, RoutingChannel.MEDIA)
                } else {
                    AudioRoutingController.setChannelAsync(context, RoutingChannel.MEDIA, desired)
                }
            }
            WearCommand.SET_CALL_ROUTING -> {
                val desired = cmd.boolArg
                if (desired == null) {
                    AudioRoutingController.toggleChannelAsync(context, RoutingChannel.CALLS)
                } else {
                    AudioRoutingController.setChannelAsync(context, RoutingChannel.CALLS, desired)
                }
            }
        }
    }
}

class WearMessageListenerService : WearableListenerService() {
    override fun onMessageReceived(messageEvent: MessageEvent) {
        when (messageEvent.path) {
            SyncPaths.CMD_MESSAGE -> {
                val cmd = WearCommand.decode(messageEvent.data) ?: return
                OpenHearService.addLog("watch cmd: ${cmd.type} ${cmd.strArg ?: cmd.intArg ?: ""}".trim())
                WearSyncBridge.dispatchWatchCommand(applicationContext, cmd)
                OpenHearService.requestSyncNow.tryEmit(Unit)
            }
            SyncPaths.REQUEST_STATE -> {
                OpenHearService.requestSyncNow.tryEmit(Unit)
            }
            SyncPaths.PING -> {
                runCatching {
                    Wearable.getMessageClient(applicationContext)
                        .sendMessage(messageEvent.sourceNodeId, SyncPaths.PONG, "pong".toByteArray())
                }
                OpenHearService.requestSyncNow.tryEmit(Unit)
            }
            SyncPaths.PONG -> {
                WearSyncBridge.lastPongAtMs.value = System.currentTimeMillis()
            }
        }
    }
}
