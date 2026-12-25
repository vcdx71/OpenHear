package com.openhear.wear.widget

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.remote.creation.compose.action.RemoteAction
import androidx.compose.remote.creation.compose.action.rememberPendingIntentAction
import androidx.compose.remote.creation.compose.layout.RemoteAlignment
import androidx.compose.remote.creation.compose.layout.RemoteArrangement
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.layout.RemoteColumn
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.compose.layout.RemoteImage
import androidx.compose.remote.creation.compose.layout.RemoteRow
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.background
import androidx.compose.remote.creation.compose.modifier.border
import androidx.compose.remote.creation.compose.modifier.clickable
import androidx.compose.remote.creation.compose.modifier.clip
import androidx.compose.remote.creation.compose.modifier.fillMaxHeight
import androidx.compose.remote.creation.compose.modifier.fillMaxSize
import androidx.compose.remote.creation.compose.modifier.fillMaxWidth
import androidx.compose.remote.creation.compose.modifier.padding
import androidx.compose.remote.creation.compose.modifier.size
import androidx.compose.remote.creation.compose.shapes.RemoteRoundedCornerShape
import androidx.compose.remote.creation.compose.state.RemoteColor
import androidx.compose.remote.creation.compose.state.RemoteImageBitmap
import androidx.compose.remote.creation.compose.state.asRemoteTextUnit
import androidx.compose.remote.creation.compose.state.rc
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.remote.creation.compose.state.rs
import androidx.compose.remote.creation.compose.text.RemoteFontWeight
import androidx.compose.remote.creation.compose.text.RemoteTextAlign
import androidx.compose.remote.creation.compose.text.RemoteTextOverflow
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.unit.sp
import androidx.glance.wear.AssociateWithGlanceWearWidget
import androidx.glance.wear.GlanceWearWidget
import androidx.glance.wear.GlanceWearWidgetService
import androidx.glance.wear.WearWidgetBrush
import androidx.glance.wear.WearWidgetData
import androidx.glance.wear.WearWidgetDocument
import androidx.glance.wear.color
import androidx.glance.wear.core.ContainerInfo
import androidx.glance.wear.core.WearWidgetParams
import androidx.glance.wear.tooling.preview.RectangularAllWidgetPreviewParams
import androidx.glance.wear.tooling.preview.RoundAllWidgetPreviewParams
import androidx.glance.wear.tooling.preview.SquircleAllWidgetPreviewParams
import androidx.glance.wear.tooling.preview.WearWidgetPreview
import androidx.wear.compose.remote.material3.RemoteText
import com.openhear.sync.FavoriteSyncItem
import com.openhear.sync.ProgramSyncItem
import com.openhear.sync.WearCommand
import com.openhear.sync.WearStateSnapshot
import com.openhear.wear.MainActivity
import com.openhear.wear.complication.SceneIconRenderer
import com.openhear.wear.data.WearStateStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

const val ACTION_AUDIO_WIDGET_TOGGLE_MEDIA = "com.openhear.wear.ACTION_AUDIO_WIDGET_TOGGLE_MEDIA"
const val ACTION_AUDIO_WIDGET_TOGGLE_CALLS = "com.openhear.wear.ACTION_AUDIO_WIDGET_TOGGLE_CALLS"
const val ACTION_AUDIO_WIDGET_APPLY_SCENE = "com.openhear.wear.ACTION_AUDIO_WIDGET_APPLY_SCENE"
const val ACTION_AUDIO_WIDGET_CYCLE_SCENE = "com.openhear.wear.ACTION_AUDIO_WIDGET_CYCLE_SCENE"
const val ACTION_AUDIO_WIDGET_SELECT_PROGRAM = "com.openhear.wear.ACTION_AUDIO_WIDGET_SELECT_PROGRAM"

const val EXTRA_WIDGET_SCENE_ID = "scene_id"
const val EXTRA_WIDGET_PROGRAM_INDEX = "program_index"

/**
 * Pure Kotlin slot-planning and formatting logic for [OpenHearAudioScenesWidget] (JVM-testable).
 */
object AudioScenesWidgetModel {

    sealed interface BottomSlot {
        data class DirectScene(val scene: FavoriteSyncItem, val active: Boolean) : BottomSlot
        data class CycleScene(val label: String, val positionTag: String) : BottomSlot
        data class DirectProgram(val program: ProgramSyncItem, val active: Boolean) : BottomSlot
        data class OpenApp(val label: String) : BottomSlot
    }

    /**
     * Builds up to 3 bottom-row quick slots for the `LARGE` widget container:
     * - 1..3 quick scenes -> all shown directly as 1-tap scene buttons
     * - 4+ quick scenes -> 2 direct scene buttons (guaranteeing the active scene is visible) + Next
     * - 0 saved scenes -> up to 3 hardware program buttons
     * - offline / empty -> Open App prompt
     */
    fun buildBottomSlots(snapshot: WearStateSnapshot?): List<BottomSlot> {
        if (snapshot == null) return listOf(BottomSlot.OpenApp("Open OpenHear"))

        val quick = snapshot.quickScenes()
        if (quick.isNotEmpty()) {
            if (quick.size <= 3) {
                return quick.map { scene ->
                    BottomSlot.DirectScene(scene = scene, active = scene.id == snapshot.activeSceneId)
                }
            }
            val activeIdx = quick.indexOfFirst { it.id == snapshot.activeSceneId }
            val chosen = if (activeIdx >= 2) {
                listOf(quick[activeIdx], quick[(activeIdx + 1) % quick.size])
            } else {
                quick.take(2)
            }
            val posTag = if (activeIdx >= 0) "${activeIdx + 1}/${quick.size}" else "${quick.size}"
            return chosen.map { scene ->
                BottomSlot.DirectScene(scene = scene, active = scene.id == snapshot.activeSceneId)
            } + BottomSlot.CycleScene(label = "Next", positionTag = posTag)
        }

        if (snapshot.programs.isNotEmpty()) {
            return snapshot.programs.take(3).map { prog ->
                BottomSlot.DirectProgram(program = prog, active = prog.index == snapshot.activeProgramIndex)
            }
        }

        return listOf(BottomSlot.OpenApp("Open OpenHear"))
    }

    fun routingSubtitle(
        snapshot: WearStateSnapshot?,
        toAids: Boolean,
        offLabel: String,
    ): String = when {
        snapshot == null -> "Offline"
        !snapshot.routingControlAvailable && !snapshot.demoMode -> "Setup"
        toAids -> "Aids"
        else -> offLabel
    }

    fun canDirectToggle(snapshot: WearStateSnapshot?): Boolean =
        snapshot != null && (snapshot.routingControlAvailable || snapshot.demoMode)

    fun compactSceneHeadline(snapshot: WearStateSnapshot?): String {
        if (snapshot == null) return "Scenes"
        val active = snapshot.activeScene()
        if (active != null) return active.name
        snapshot.activeSceneName?.takeIf { it.isNotBlank() }?.let { return it }
        val quick = snapshot.quickScenes()
        if (quick.isNotEmpty()) return quick.first().name
        return snapshot.activeProgramName.ifBlank { "Scenes" }
    }

    fun compactSceneSubline(snapshot: WearStateSnapshot?): String {
        if (snapshot == null) return "Open"
        val quick = snapshot.quickScenes()
        if (quick.isEmpty()) return "Prog"
        val idx = quick.indexOfFirst { it.id == snapshot.activeSceneId }
        return when {
            idx >= 0 && quick.size > 1 -> "${idx + 1}/${quick.size}"
            quick.size > 1 -> "Cycle"
            else -> "Active"
        }
    }

    /** Blends an accent ARGB color onto the dark card base `#0E161E` for an active tinted pill. */
    fun blendOntoDark(accentArgb: Int, alphaFraction: Float = 0.24f): Int {
        val baseR = 0x0E
        val baseG = 0x16
        val baseB = 0x1E
        val srcR = (accentArgb shr 16) and 0xFF
        val srcG = (accentArgb shr 8) and 0xFF
        val srcB = accentArgb and 0xFF
        val inv = 1f - alphaFraction
        val r = (srcR * alphaFraction + baseR * inv).toInt().coerceIn(0, 255)
        val g = (srcG * alphaFraction + baseG * inv).toInt().coerceIn(0, 255)
        val b = (srcB * alphaFraction + baseB * inv).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }
}

@AssociateWithGlanceWearWidget(OpenHearAudioScenesWidget::class)
class OpenHearAudioScenesWidgetService : GlanceWearWidgetService() {
    override val widget: GlanceWearWidget = OpenHearAudioScenesWidget()
}

/**
 * Unified Wear OS widget combining quick **Media audio** and **Phone calls** routing toggles
 * alongside 1-tap **Scenes** (or hardware programs when no scenes are saved).
 */
class OpenHearAudioScenesWidget : GlanceWearWidget() {

    override suspend fun provideWidgetData(
        context: Context,
        params: WearWidgetParams,
    ): WearWidgetData {
        val isSmall = params.containerType == ContainerInfo.CONTAINER_TYPE_SMALL
        val isFullscreen = params.containerType == ContainerInfo.CONTAINER_TYPE_TILE_COMPAT
        val snap = WearStateStore.currentOrCached(context)
        val mediaOn = snap?.mediaRoutingToAids != false
        val callsOn = snap?.callRoutingToAids != false
        val canToggle = AudioScenesWidgetModel.canDirectToggle(snap)

        val mediaIconColor = if (canToggle && mediaOn) 0xFF26D0CE.toInt() else 0xFF93A4B5.toInt()
        val callsIconColor = if (canToggle && callsOn) 0xFF38BDF8.toInt() else 0xFF93A4B5.toInt()
        val mediaIcon = SceneIconRenderer.tintedGlyphBitmap(
            iconKey = if (mediaOn) "media_on" else "media_off",
            colorInt = mediaIconColor,
            sizePx = 40,
        )
        val callsIcon = SceneIconRenderer.tintedGlyphBitmap(
            iconKey = if (callsOn) "phone" else "calls_off",
            colorInt = callsIconColor,
            sizePx = 40,
        )

        val slots = AudioScenesWidgetModel.buildBottomSlots(snap)
        val slotIcons: List<Bitmap?> = slots.map { slot ->
            when (slot) {
                is AudioScenesWidgetModel.BottomSlot.DirectScene -> {
                    val colorInt = SceneIconRenderer.resolveColor(slot.scene.colorArgb, slot.scene.colorIndex)
                    SceneIconRenderer.coloredBadgeBitmap(slot.scene.iconKey, colorInt, sizePx = 40)
                }
                is AudioScenesWidgetModel.BottomSlot.CycleScene -> {
                    SceneIconRenderer.tintedGlyphBitmap("cycle", 0xFF26D0CE.toInt(), sizePx = 40)
                }
                is AudioScenesWidgetModel.BottomSlot.DirectProgram -> {
                    val colorInt = if (slot.active) 0xFF26D0CE.toInt() else 0xFF475569.toInt()
                    SceneIconRenderer.coloredBadgeBitmap(slot.program.iconKey, colorInt, sizePx = 40)
                }
                is AudioScenesWidgetModel.BottomSlot.OpenApp -> null
            }
        }

        val activeScene = snap?.activeScene()
        val compactSceneColorInt = when {
            activeScene != null -> SceneIconRenderer.resolveColor(activeScene.colorArgb, activeScene.colorIndex)
            snap?.activeSceneColorArgb != null -> SceneIconRenderer.resolveColor(
                snap.activeSceneColorArgb,
                snap.activeSceneColorIndex,
            )
            else -> 0xFF26D0CE.toInt()
        }
        val compactSceneIconKey = activeScene?.iconKey
            ?: snap?.activeSceneIconKey
            ?: snap?.quickScenes()?.firstOrNull()?.iconKey
            ?: "all_around"
        val compactSceneIcon = SceneIconRenderer.coloredBadgeBitmap(
            iconKey = compactSceneIconKey,
            bgColorInt = compactSceneColorInt,
            sizePx = 40,
        )

        return WearWidgetDocument(
            background = WearWidgetBrush.color(Color(0xFF0E161E).rc),
        ) {
            OpenHearAudioScenesWidgetContent(
                isLarge = !isSmall,
                isFullscreen = isFullscreen,
                snapshot = snap,
                mediaIcon = mediaIcon,
                callsIcon = callsIcon,
                slots = slots,
                slotIcons = slotIcons,
                compactSceneIcon = compactSceneIcon,
                compactSceneColorInt = compactSceneColorInt,
            )
        }
    }
}

@RemoteComposable
@Composable
fun OpenHearAudioScenesWidgetContent(
    isLarge: Boolean,
    isFullscreen: Boolean = false,
    snapshot: WearStateSnapshot?,
    mediaIcon: Bitmap,
    callsIcon: Bitmap,
    slots: List<AudioScenesWidgetModel.BottomSlot>,
    slotIcons: List<Bitmap?>,
    compactSceneIcon: Bitmap,
    compactSceneColorInt: Int,
) {
    val openApp = rememberPendingIntentAction { ctx ->
        PendingIntent.getActivity(
            ctx,
            210,
            Intent(ctx, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
    val toggleMediaAction = rememberPendingIntentAction { ctx ->
        PendingIntent.getBroadcast(
            ctx,
            211,
            Intent(ctx, OpenHearAudioScenesWidgetReceiver::class.java)
                .setAction(ACTION_AUDIO_WIDGET_TOGGLE_MEDIA),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
    val toggleCallsAction = rememberPendingIntentAction { ctx ->
        PendingIntent.getBroadcast(
            ctx,
            212,
            Intent(ctx, OpenHearAudioScenesWidgetReceiver::class.java)
                .setAction(ACTION_AUDIO_WIDGET_TOGGLE_CALLS),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
    val cycleSceneAction = rememberPendingIntentAction { ctx ->
        PendingIntent.getBroadcast(
            ctx,
            213,
            Intent(ctx, OpenHearAudioScenesWidgetReceiver::class.java)
                .setAction(ACTION_AUDIO_WIDGET_CYCLE_SCENE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    val canToggle = AudioScenesWidgetModel.canDirectToggle(snapshot)
    val mediaOn = snapshot?.mediaRoutingToAids != false
    val callsOn = snapshot?.callRoutingToAids != false

    val mediaActive = canToggle && mediaOn
    val callsActive = canToggle && callsOn

    val mediaBg = if (mediaActive) Color(0xFF0E3D42).rc else Color(0xFF192430).rc
    val mediaBorder = if (mediaActive) Color(0xFF26D0CE).rc else Color(0xFF334457).rc
    val mediaTitleColor = if (mediaActive) Color(0xFFE6EDF3).rc else Color(0xFFC2D0DE).rc
    val mediaSubColor = if (mediaActive) Color(0xFF7CF2EF).rc else Color(0xFF93A4B5).rc

    val callsBg = if (callsActive) Color(0xFF0C354A).rc else Color(0xFF192430).rc
    val callsBorder = if (callsActive) Color(0xFF38BDF8).rc else Color(0xFF334457).rc
    val callsTitleColor = if (callsActive) Color(0xFFE6EDF3).rc else Color(0xFFC2D0DE).rc
    val callsSubColor = if (callsActive) Color(0xFF93DDFF).rc else Color(0xFF93A4B5).rc

    val mediaSub = AudioScenesWidgetModel.routingSubtitle(snapshot, mediaOn, offLabel = "Phone")
    val callsSub = AudioScenesWidgetModel.routingSubtitle(snapshot, callsOn, offLabel = "Phone")

    val mediaClick: RemoteAction = if (canToggle) toggleMediaAction else openApp
    val callsClick: RemoteAction = if (canToggle) toggleCallsAction else openApp

    if (!isLarge) {
        // SMALL (224x84 dp): 3 equal-width tactile 1-tap tiles — Media | Calls | Active Scene (cycle)
        val tileShape = RemoteRoundedCornerShape(16.rdp)
        val sceneBg = Color(AudioScenesWidgetModel.blendOntoDark(compactSceneColorInt, 0.22f)).rc
        val sceneBorder = Color(compactSceneColorInt).rc
        val sceneAction = if (snapshot != null && snapshot.quickScenes().isNotEmpty()) {
            cycleSceneAction
        } else {
            openApp
        }

        RemoteRow(
            modifier = RemoteModifier
                .fillMaxSize()
                .padding(horizontal = 8.rdp, vertical = 7.rdp)
                .clickable(openApp),
            horizontalArrangement = RemoteArrangement.spacedBy(6.rdp),
            verticalAlignment = RemoteAlignment.CenterVertically,
        ) {
            CompactWidgetTile(
                modifier = RemoteModifier.weight(1f.rf).fillMaxHeight(),
                shape = tileShape,
                containerColor = mediaBg,
                borderColor = mediaBorder,
                icon = mediaIcon,
                title = "Media",
                subtitle = mediaSub,
                titleColor = mediaTitleColor,
                subtitleColor = mediaSubColor,
                onClick = mediaClick,
            )
            CompactWidgetTile(
                modifier = RemoteModifier.weight(1f.rf).fillMaxHeight(),
                shape = tileShape,
                containerColor = callsBg,
                borderColor = callsBorder,
                icon = callsIcon,
                title = "Calls",
                subtitle = callsSub,
                titleColor = callsTitleColor,
                subtitleColor = callsSubColor,
                onClick = callsClick,
            )
            CompactWidgetTile(
                modifier = RemoteModifier.weight(1f.rf).fillMaxHeight(),
                shape = tileShape,
                containerColor = sceneBg,
                borderColor = sceneBorder,
                icon = compactSceneIcon,
                title = AudioScenesWidgetModel.compactSceneHeadline(snapshot),
                subtitle = AudioScenesWidgetModel.compactSceneSubline(snapshot),
                titleColor = Color(0xFFE6EDF3).rc,
                subtitleColor = Color(0xFFB5C7D8).rc,
                onClick = sceneAction,
            )
        }
    } else {
        // LARGE (232x144 dp) or FULLSCREEN round tile: Media + Calls toggles over direct 1-tap Scenes
        val routingShape = RemoteRoundedCornerShape(18.rdp)
        val sceneShape = RemoteRoundedCornerShape(16.rdp)

        RemoteColumn(
            modifier = RemoteModifier
                .fillMaxSize()
                .then(
                    if (isFullscreen) {
                        RemoteModifier
                            .padding(horizontal = 22.rdp)
                            .padding(top = 22.rdp, bottom = 36.rdp)
                    } else {
                        RemoteModifier.padding(horizontal = 10.rdp, vertical = 10.rdp)
                    },
                )
                .clickable(openApp),
            verticalArrangement = RemoteArrangement.spacedBy(if (isFullscreen) 7.rdp else 8.rdp),
            horizontalAlignment = RemoteAlignment.CenterHorizontally,
        ) {
            if (isFullscreen) {
                val leftPct = snapshot?.left?.batteryPercent?.let { "L $it%" }
                val rightPct = snapshot?.right?.batteryPercent?.let { "R $it%" }
                val headerText = listOfNotNull(leftPct, rightPct)
                    .takeIf { it.isNotEmpty() }
                    ?.joinToString(" · ")
                    ?: "OpenHear"
                RemoteText(
                    text = headerText.rs,
                    color = Color(0xFF93A4B5).rc,
                    fontSize = 11.sp.asRemoteTextUnit(),
                    fontWeight = RemoteFontWeight.Medium,
                    maxLines = 1,
                    overflow = RemoteTextOverflow.Ellipsis,
                )
            }
            // Row 1: Media & Calls routing toggles
            RemoteRow(
                modifier = RemoteModifier
                    .fillMaxWidth()
                    .weight(1f.rf),
                horizontalArrangement = RemoteArrangement.spacedBy(8.rdp),
                verticalAlignment = RemoteAlignment.CenterVertically,
            ) {
                RoutingPillTile(
                    modifier = RemoteModifier.weight(1f.rf).fillMaxHeight(),
                    shape = routingShape,
                    containerColor = mediaBg,
                    borderColor = mediaBorder,
                    icon = mediaIcon,
                    title = "Media",
                    subtitle = mediaSub,
                    titleColor = mediaTitleColor,
                    subtitleColor = mediaSubColor,
                    onClick = mediaClick,
                )
                RoutingPillTile(
                    modifier = RemoteModifier.weight(1f.rf).fillMaxHeight(),
                    shape = routingShape,
                    containerColor = callsBg,
                    borderColor = callsBorder,
                    icon = callsIcon,
                    title = "Calls",
                    subtitle = callsSub,
                    titleColor = callsTitleColor,
                    subtitleColor = callsSubColor,
                    onClick = callsClick,
                )
            }

            // Row 2: Direct 1-tap Scenes (or programs / Open App fallback)
            RemoteRow(
                modifier = RemoteModifier
                    .fillMaxWidth()
                    .weight(1f.rf),
                horizontalArrangement = RemoteArrangement.spacedBy(6.rdp),
                verticalAlignment = RemoteAlignment.CenterVertically,
            ) {
                slots.forEachIndexed { index, slot ->
                    val slotIcon = slotIcons.getOrNull(index)
                    when (slot) {
                        is AudioScenesWidgetModel.BottomSlot.DirectScene -> {
                            val accentInt = SceneIconRenderer.resolveColor(slot.scene.colorArgb, slot.scene.colorIndex)
                            val bg = if (slot.active) {
                                Color(AudioScenesWidgetModel.blendOntoDark(accentInt, 0.28f)).rc
                            } else {
                                Color(0xFF17222D).rc
                            }
                            val border = if (slot.active) Color(accentInt).rc else Color(0xFF2B3B4C).rc
                            val applyAction = rememberPendingIntentAction { ctx ->
                                PendingIntent.getBroadcast(
                                    ctx,
                                    220 + index,
                                    Intent(ctx, OpenHearAudioScenesWidgetReceiver::class.java)
                                        .setAction(ACTION_AUDIO_WIDGET_APPLY_SCENE)
                                        .putExtra(EXTRA_WIDGET_SCENE_ID, slot.scene.id),
                                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                                )
                            }
                            SceneSlotTile(
                                modifier = RemoteModifier.weight(1f.rf).fillMaxHeight(),
                                shape = sceneShape,
                                containerColor = bg,
                                borderColor = border,
                                icon = slotIcon,
                                label = slot.scene.name,
                                active = slot.active,
                                onClick = applyAction,
                            )
                        }

                        is AudioScenesWidgetModel.BottomSlot.CycleScene -> {
                            SceneSlotTile(
                                modifier = RemoteModifier.weight(1f.rf).fillMaxHeight(),
                                shape = sceneShape,
                                containerColor = Color(0xFF17222D).rc,
                                borderColor = Color(0xFF2B3B4C).rc,
                                icon = slotIcon,
                                label = "${slot.label} ${slot.positionTag}",
                                active = false,
                                onClick = cycleSceneAction,
                            )
                        }

                        is AudioScenesWidgetModel.BottomSlot.DirectProgram -> {
                            val bg = if (slot.active) Color(0xFF0E3D42).rc else Color(0xFF17222D).rc
                            val border = if (slot.active) Color(0xFF26D0CE).rc else Color(0xFF2B3B4C).rc
                            val progAction = rememberPendingIntentAction { ctx ->
                                PendingIntent.getBroadcast(
                                    ctx,
                                    230 + index,
                                    Intent(ctx, OpenHearAudioScenesWidgetReceiver::class.java)
                                        .setAction(ACTION_AUDIO_WIDGET_SELECT_PROGRAM)
                                        .putExtra(EXTRA_WIDGET_PROGRAM_INDEX, slot.program.index),
                                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                                )
                            }
                            SceneSlotTile(
                                modifier = RemoteModifier.weight(1f.rf).fillMaxHeight(),
                                shape = sceneShape,
                                containerColor = bg,
                                borderColor = border,
                                icon = slotIcon,
                                label = slot.program.name,
                                active = slot.active,
                                onClick = progAction,
                            )
                        }

                        is AudioScenesWidgetModel.BottomSlot.OpenApp -> {
                            RemoteBox(
                                modifier = RemoteModifier
                                    .weight(1f.rf)
                                    .fillMaxHeight()
                                    .clip(sceneShape)
                                    .background(Color(0xFF17222D).rc)
                                    .border(1.rdp, Color(0xFF2B3B4C).rc, sceneShape)
                                    .clickable(openApp),
                                contentAlignment = RemoteAlignment.Center,
                            ) {
                                RemoteText(
                                    text = slot.label.rs,
                                    color = Color(0xFF26D0CE).rc,
                                    fontSize = 12.sp.asRemoteTextUnit(),
                                    fontWeight = RemoteFontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = RemoteTextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@RemoteComposable
@Composable
private fun RoutingPillTile(
    modifier: RemoteModifier,
    shape: RemoteRoundedCornerShape,
    containerColor: RemoteColor,
    borderColor: RemoteColor,
    icon: Bitmap,
    title: String,
    subtitle: String,
    titleColor: RemoteColor,
    subtitleColor: RemoteColor,
    onClick: RemoteAction,
) {
    RemoteRow(
        modifier = modifier
            .clip(shape)
            .background(containerColor)
            .border(1.rdp, borderColor, shape)
            .clickable(onClick)
            .padding(horizontal = 8.rdp, vertical = 6.rdp),
        horizontalArrangement = RemoteArrangement.spacedBy(5.rdp),
        verticalAlignment = RemoteAlignment.CenterVertically,
    ) {
        RemoteImage(
            bitmap = RemoteImageBitmap(icon.asImageBitmap()),
            contentDescription = title.rs,
            modifier = RemoteModifier.size(20.rdp),
        )
        RemoteColumn(
            verticalArrangement = RemoteArrangement.Center,
            horizontalAlignment = RemoteAlignment.Start,
        ) {
            RemoteText(
                text = title.rs,
                color = titleColor,
                fontSize = 12.sp.asRemoteTextUnit(),
                fontWeight = RemoteFontWeight.SemiBold,
                maxLines = 1,
                overflow = RemoteTextOverflow.Ellipsis,
            )
            RemoteText(
                text = subtitle.rs,
                color = subtitleColor,
                fontSize = 10.sp.asRemoteTextUnit(),
                fontWeight = RemoteFontWeight.Medium,
                maxLines = 1,
                overflow = RemoteTextOverflow.Ellipsis,
            )
        }
    }
}

@RemoteComposable
@Composable
private fun CompactWidgetTile(
    modifier: RemoteModifier,
    shape: RemoteRoundedCornerShape,
    containerColor: RemoteColor,
    borderColor: RemoteColor,
    icon: Bitmap,
    title: String,
    subtitle: String,
    titleColor: RemoteColor,
    subtitleColor: RemoteColor,
    onClick: RemoteAction,
) {
    RemoteColumn(
        modifier = modifier
            .clip(shape)
            .background(containerColor)
            .border(1.rdp, borderColor, shape)
            .clickable(onClick)
            .padding(horizontal = 4.rdp, vertical = 5.rdp),
        verticalArrangement = RemoteArrangement.Center,
        horizontalAlignment = RemoteAlignment.CenterHorizontally,
    ) {
        RemoteImage(
            bitmap = RemoteImageBitmap(icon.asImageBitmap()),
            contentDescription = title.rs,
            modifier = RemoteModifier.size(18.rdp),
        )
        RemoteText(
            text = title.rs,
            color = titleColor,
            fontSize = 10.sp.asRemoteTextUnit(),
            fontWeight = RemoteFontWeight.SemiBold,
            textAlign = RemoteTextAlign.Center,
            maxLines = 1,
            overflow = RemoteTextOverflow.Ellipsis,
            modifier = RemoteModifier.padding(top = 2.rdp),
        )
        RemoteText(
            text = subtitle.rs,
            color = subtitleColor,
            fontSize = 9.sp.asRemoteTextUnit(),
            fontWeight = RemoteFontWeight.Medium,
            textAlign = RemoteTextAlign.Center,
            maxLines = 1,
            overflow = RemoteTextOverflow.Ellipsis,
        )
    }
}

@RemoteComposable
@Composable
private fun SceneSlotTile(
    modifier: RemoteModifier,
    shape: RemoteRoundedCornerShape,
    containerColor: RemoteColor,
    borderColor: RemoteColor,
    icon: Bitmap?,
    label: String,
    active: Boolean,
    onClick: RemoteAction,
) {
    RemoteColumn(
        modifier = modifier
            .clip(shape)
            .background(containerColor)
            .border(1.rdp, borderColor, shape)
            .clickable(onClick)
            .padding(horizontal = 4.rdp, vertical = 5.rdp),
        verticalArrangement = RemoteArrangement.Center,
        horizontalAlignment = RemoteAlignment.CenterHorizontally,
    ) {
        if (icon != null) {
            RemoteImage(
                bitmap = RemoteImageBitmap(icon.asImageBitmap()),
                contentDescription = label.rs,
                modifier = RemoteModifier.size(20.rdp),
            )
        }
        RemoteText(
            text = label.rs,
            color = if (active) Color(0xFFE6EDF3).rc else Color(0xFFC2D0DE).rc,
            fontSize = 10.sp.asRemoteTextUnit(),
            fontWeight = if (active) RemoteFontWeight.SemiBold else RemoteFontWeight.Medium,
            textAlign = RemoteTextAlign.Center,
            maxLines = 1,
            overflow = RemoteTextOverflow.Ellipsis,
            modifier = RemoteModifier.padding(top = 3.rdp),
        )
    }
}

/** Handles background tap broadcasts from [OpenHearAudioScenesWidget] with instant optimistic updates. */
class OpenHearAudioScenesWidgetReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val app = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val snap = WearStateStore.currentOrCached(app)
                when (intent.action) {
                    ACTION_AUDIO_WIDGET_TOGGLE_MEDIA -> {
                        val next = !(snap?.mediaRoutingToAids ?: true)
                        WearStateStore.optimisticSetMediaRouting(app, next)
                        WearStateStore.sendCommandBlocking(
                            app,
                            WearCommand(type = WearCommand.SET_MEDIA_ROUTING, boolArg = next),
                        )
                    }
                    ACTION_AUDIO_WIDGET_TOGGLE_CALLS -> {
                        val next = !(snap?.callRoutingToAids ?: true)
                        WearStateStore.optimisticSetCallRouting(app, next)
                        WearStateStore.sendCommandBlocking(
                            app,
                            WearCommand(type = WearCommand.SET_CALL_ROUTING, boolArg = next),
                        )
                    }
                    ACTION_AUDIO_WIDGET_APPLY_SCENE -> {
                        val sceneId = intent.getStringExtra(EXTRA_WIDGET_SCENE_ID)
                        if (!sceneId.isNullOrBlank()) {
                            snap?.favorites?.firstOrNull { it.id == sceneId }?.let { fav ->
                                WearStateStore.optimisticSelectScene(app, fav)
                            }
                            WearStateStore.sendCommandBlocking(
                                app,
                                WearCommand(type = WearCommand.APPLY_FAVORITE, strArg = sceneId),
                            )
                        }
                    }
                    ACTION_AUDIO_WIDGET_CYCLE_SCENE -> {
                        val quick = snap?.quickScenes().orEmpty()
                        if (snap != null && quick.isNotEmpty()) {
                            val curIdx = quick.indexOfFirst { it.id == snap.activeSceneId }
                            val next = quick[if (curIdx >= 0) (curIdx + 1) % quick.size else 0]
                            WearStateStore.optimisticSelectScene(app, next)
                            WearStateStore.sendCommandBlocking(
                                app,
                                WearCommand(type = WearCommand.APPLY_FAVORITE, strArg = next.id),
                            )
                        } else {
                            WearStateStore.sendCommandBlocking(
                                app,
                                WearCommand(type = WearCommand.CYCLE_SCENE),
                            )
                        }
                    }
                    ACTION_AUDIO_WIDGET_SELECT_PROGRAM -> {
                        val progIndex = intent.getIntExtra(EXTRA_WIDGET_PROGRAM_INDEX, -1)
                        if (progIndex >= 0) {
                            snap?.programs?.firstOrNull { it.index == progIndex }?.let { prog ->
                                WearStateStore.optimisticSelectProgram(app, prog.index, prog.name)
                            }
                            WearStateStore.sendCommandBlocking(
                                app,
                                WearCommand(type = WearCommand.SELECT_PROGRAM, intArg = progIndex),
                            )
                        }
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }
}

@Preview(
    name = "Squircle",
    device = "spec:width=1000dp,height=1000dp,dpi=320",
)
@Composable
fun OpenHearAudioScenesWidgetSquirclePreview(
    @PreviewParameter(SquircleAllWidgetPreviewParams::class)
    params: WearWidgetParams,
) {
    WearWidgetPreview(OpenHearAudioScenesWidget(), params)
}

@Preview(
    name = "Round",
    device = "spec:width=1000dp,height=1000dp,dpi=320",
)
@Composable
fun OpenHearAudioScenesWidgetRoundPreview(
    @PreviewParameter(RoundAllWidgetPreviewParams::class)
    params: WearWidgetParams,
) {
    WearWidgetPreview(OpenHearAudioScenesWidget(), params)
}

@Preview(
    name = "Widget Preview Asset",
    device = "spec:width=1000dp,height=1000dp,dpi=320",
)
@Composable
fun OpenHearAudioScenesWidgetCatalogPreview(
    @PreviewParameter(RectangularAllWidgetPreviewParams::class)
    params: WearWidgetParams,
) {
    WearWidgetPreview(OpenHearAudioScenesWidget(), params)
}
