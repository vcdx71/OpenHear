package com.openhear.wear.complication

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.LongTextComplicationData
import androidx.wear.watchface.complications.data.MonochromaticImage
import androidx.wear.watchface.complications.data.MonochromaticImageComplicationData
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.RangedValueComplicationData
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.data.SmallImage
import androidx.wear.watchface.complications.data.SmallImageComplicationData
import androidx.wear.watchface.complications.data.SmallImageType
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingComplicationDataSourceService
import com.openhear.sync.FavoriteSyncItem
import com.openhear.sync.WearCommand
import com.openhear.sync.WearStateSnapshot
import com.openhear.wear.MainActivity
import com.openhear.wear.R
import com.openhear.wear.data.WearStateStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Watch face complication showing hearing aid battery percentage (lowest ear / L+R pair). */
class HearingAidBatteryComplicationService : SuspendingComplicationDataSourceService() {

    private fun tapIntent(): PendingIntent = PendingIntent.getActivity(
        this,
        301,
        Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun icon(): MonochromaticImage =
        MonochromaticImage.Builder(Icon.createWithResource(this, R.drawable.ic_stat_openhear)).build()

    override fun getPreviewData(type: ComplicationType): ComplicationData? = buildData(type, 84, 79, false)

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? {
        val snap = WearStateStore.currentOrCached(this)
        return buildData(
            type = request.complicationType,
            left = snap?.left?.batteryPercent,
            right = snap?.right?.batteryPercent,
            muted = snap?.allMuted == true,
        )
    }

    private fun buildData(type: ComplicationType, left: Int?, right: Int?, muted: Boolean): ComplicationData? {
        val minVal = listOfNotNull(left, right).minOrNull()
        val desc = PlainComplicationText.Builder("Hearing aid battery").build()
        val shortText = when {
            muted -> "MUTE"
            minVal != null -> "$minVal%"
            else -> "—"
        }
        val pairText = "L ${left?.let { "$it%" } ?: "—"} · R ${right?.let { "$it%" } ?: "—"}"
        return when (type) {
            ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(
                text = PlainComplicationText.Builder(shortText).build(),
                contentDescription = desc,
            )
                .setTitle(PlainComplicationText.Builder("Aids").build())
                .setMonochromaticImage(icon())
                .setTapAction(tapIntent())
                .build()

            ComplicationType.LONG_TEXT -> LongTextComplicationData.Builder(
                text = PlainComplicationText.Builder(if (muted) "Muted · $pairText" else pairText).build(),
                contentDescription = desc,
            )
                .setTitle(PlainComplicationText.Builder("OpenHear").build())
                .setMonochromaticImage(icon())
                .setTapAction(tapIntent())
                .build()

            ComplicationType.RANGED_VALUE -> RangedValueComplicationData.Builder(
                value = (minVal ?: 0).toFloat().coerceIn(0f, 100f),
                min = 0f,
                max = 100f,
                contentDescription = desc,
            )
                .setText(PlainComplicationText.Builder(shortText).build())
                .setTitle(PlainComplicationText.Builder("Aids").build())
                .setMonochromaticImage(icon())
                .setTapAction(tapIntent())
                .build()

            else -> null
        }
    }
}

/** Watch face complication showing the active hearing aid program or MUTED status. */
class HearingAidProgramComplicationService : SuspendingComplicationDataSourceService() {

    private fun tapIntent(): PendingIntent = PendingIntent.getActivity(
        this,
        302,
        Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun icon(): MonochromaticImage =
        MonochromaticImage.Builder(Icon.createWithResource(this, R.drawable.ic_stat_openhear)).build()

    override fun getPreviewData(type: ComplicationType): ComplicationData? =
        buildData(type, "All-Around", 9, false)

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? {
        val snap = WearStateStore.currentOrCached(this)
        return buildData(
            type = request.complicationType,
            program = snap?.activeProgramName,
            vol = snap?.volumeStep,
            muted = snap?.allMuted == true,
        )
    }

    private fun buildData(type: ComplicationType, program: String?, vol: Int?, muted: Boolean): ComplicationData? {
        val desc = PlainComplicationText.Builder("Active hearing aid program").build()
        val label = when {
            muted -> "Muted"
            program != null -> program
            else -> "Offline"
        }
        return when (type) {
            ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(
                text = PlainComplicationText.Builder(label.take(7)).build(),
                contentDescription = desc,
            )
                .setTitle(PlainComplicationText.Builder(if (vol != null && !muted) "V$vol" else "Hear").build())
                .setMonochromaticImage(icon())
                .setTapAction(tapIntent())
                .build()

            ComplicationType.LONG_TEXT -> LongTextComplicationData.Builder(
                text = PlainComplicationText.Builder(
                    if (vol != null && !muted) "$label · Vol $vol" else label,
                ).build(),
                contentDescription = desc,
            )
                .setTitle(PlainComplicationText.Builder("OpenHear").build())
                .setMonochromaticImage(icon())
                .setTapAction(tapIntent())
                .build()

            else -> null
        }
    }
}

/**
 * Tap-to-cycle watch face complication rotating through the user's chosen favorite scenes
 * (shared with the phone Live Update pill) and displaying the active scene's real icon & color.
 */
class HearingAidSceneComplicationService : SuspendingComplicationDataSourceService() {

    private fun cycleTapIntent(): PendingIntent = PendingIntent.getBroadcast(
        this,
        303,
        Intent(this, SceneComplicationReceiver::class.java).setAction(SceneComplicationReceiver.ACTION_CYCLE_SCENE),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    override fun getPreviewData(type: ComplicationType): ComplicationData? {
        val sample = WearStateSnapshot.sampleDemo()
        return buildData(type, sample)
    }

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? {
        val snap = WearStateStore.currentOrCached(this)
        return buildData(request.complicationType, snap)
    }

    private fun buildData(type: ComplicationType, snap: WearStateSnapshot?): ComplicationData? {
        val muted = snap?.allMuted == true
        val quick = snap?.quickScenes().orEmpty()
        val active: FavoriteSyncItem? = snap?.activeScene()
        val activeName = active?.name ?: snap?.activeSceneName
        val iconKey = when {
            muted -> "muted"
            active != null -> active.iconKey
            snap?.activeSceneIconKey != null -> snap.activeSceneIconKey
            else -> "all_around"
        }
        val colorInt = when {
            muted -> SceneIconRenderer.COLOR_MUTED.toInt()
            active != null -> SceneIconRenderer.resolveColor(active.colorArgb, active.colorIndex)
            snap?.activeSceneColorArgb != null -> SceneIconRenderer.resolveColor(snap.activeSceneColorArgb, snap.activeSceneColorIndex)
            else -> SceneIconRenderer.COLOR_IDLE.toInt()
        }

        val quickIdx = if (active != null) quick.indexOfFirst { it.id == active.id } else -1
        val positionTag = when {
            muted -> "MUTED"
            quickIdx >= 0 && quick.size > 1 -> "${quickIdx + 1}/${quick.size}"
            quick.isNotEmpty() -> "Scene"
            else -> "Hear"
        }
        val label = when {
            snap == null -> "Offline"
            muted -> "Muted"
            activeName != null -> activeName
            else -> snap.activeProgramName
        }
        val descText = when {
            activeName != null -> "Active scene: $activeName. Tap to switch favorite scene."
            else -> "Hearing aid scene: $label. Tap to switch favorite scene."
        }
        val desc = PlainComplicationText.Builder(descText).build()
        val coloredBadge = SceneIconRenderer.coloredBadgeIcon(iconKey, colorInt)
        val ambientGlyph = SceneIconRenderer.monochromeGlyphIcon(iconKey)
        val smallImage = SmallImage.Builder(coloredBadge, SmallImageType.ICON)
            .setAmbientImage(ambientGlyph)
            .build()
        val monoImage = MonochromaticImage.Builder(ambientGlyph).build()
        val tap = cycleTapIntent()

        return when (type) {
            ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(
                text = PlainComplicationText.Builder(label.take(9)).build(),
                contentDescription = desc,
            )
                .setTitle(PlainComplicationText.Builder(positionTag).build())
                .setSmallImage(smallImage)
                .setTapAction(tap)
                .build()

            ComplicationType.LONG_TEXT -> LongTextComplicationData.Builder(
                text = PlainComplicationText.Builder(label).build(),
                contentDescription = desc,
            )
                .setTitle(
                    PlainComplicationText.Builder(
                        buildString {
                            append(if (quickIdx >= 0 && quick.size > 1) "Scene ${quickIdx + 1}/${quick.size}" else "Scene")
                            snap?.activeProgramName?.takeIf { it != "—" && it != label }?.let { append(" · $it") }
                        },
                    ).build(),
                )
                .setSmallImage(smallImage)
                .setTapAction(tap)
                .build()

            ComplicationType.SMALL_IMAGE -> SmallImageComplicationData.Builder(
                smallImage = smallImage,
                contentDescription = desc,
            )
                .setTapAction(tap)
                .build()

            ComplicationType.MONOCHROMATIC_IMAGE -> MonochromaticImageComplicationData.Builder(
                monochromaticImage = monoImage,
                contentDescription = desc,
            )
                .setTapAction(tap)
                .build()

            else -> null
        }
    }
}

/** Handles watch face taps on [HearingAidSceneComplicationService] and cycles chosen favorite scenes. */
class SceneComplicationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_CYCLE_SCENE) return
        val pending = goAsync()
        val app = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val snap = WearStateStore.currentOrCached(app)
                val quick = snap?.quickScenes().orEmpty()
                if (snap != null && quick.isNotEmpty()) {
                    val curIdx = quick.indexOfFirst { it.id == snap.activeSceneId }
                    val next = quick[if (curIdx >= 0) (curIdx + 1) % quick.size else 0]
                    // Optimistic update so the watch face icon color & label flip immediately
                    WearStateStore.optimisticSelectScene(app, next)
                    WearStateStore.sendCommandBlocking(app, WearCommand(type = WearCommand.APPLY_FAVORITE, strArg = next.id))
                } else {
                    WearStateStore.sendCommandBlocking(app, WearCommand(type = WearCommand.CYCLE_SCENE))
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_CYCLE_SCENE = "com.openhear.wear.ACTION_CYCLE_SCENE"
    }
}
