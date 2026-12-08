package com.openhear.wear.complication

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.LongTextComplicationData
import androidx.wear.watchface.complications.data.MonochromaticImage
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.RangedValueComplicationData
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingComplicationDataSourceService
import com.openhear.wear.MainActivity
import com.openhear.wear.R
import com.openhear.wear.data.WearStateStore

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
