package com.openhear.wear.widget

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.compose.remote.creation.compose.action.rememberPendingIntentAction
import androidx.compose.remote.creation.compose.layout.RemoteAlignment
import androidx.compose.remote.creation.compose.layout.RemoteArrangement
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.layout.RemoteColumn
import androidx.compose.remote.creation.compose.layout.RemoteComposable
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
import androidx.compose.remote.creation.compose.shapes.RemoteRoundedCornerShape
import androidx.compose.remote.creation.compose.state.asRemoteTextUnit
import androidx.compose.remote.creation.compose.state.rc
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.remote.creation.compose.state.rs
import androidx.compose.remote.creation.compose.text.RemoteFontWeight
import androidx.compose.remote.creation.compose.text.RemoteTextOverflow
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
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
import androidx.wear.compose.remote.material3.RemoteButton
import androidx.wear.compose.remote.material3.RemoteText
import com.openhear.sync.WearCommand
import com.openhear.sync.WearStateSnapshot
import com.openhear.wear.MainActivity
import com.openhear.wear.data.WearStateStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

const val ACTION_WEAR_WIDGET_MUTE = "com.openhear.wear.ACTION_WIDGET_MUTE"
const val ACTION_WEAR_WIDGET_VOL_DOWN = "com.openhear.wear.ACTION_WIDGET_VOL_DOWN"
const val ACTION_WEAR_WIDGET_VOL_UP = "com.openhear.wear.ACTION_WIDGET_VOL_UP"
const val ACTION_WEAR_WIDGET_NEXT_PROG = "com.openhear.wear.ACTION_WIDGET_NEXT_PROG"

@AssociateWithGlanceWearWidget(OpenHearWearWidget::class)
class OpenHearWearWidgetService : GlanceWearWidgetService() {
    override val widget: GlanceWearWidget = OpenHearWearWidget()
}

class OpenHearWearWidget : GlanceWearWidget() {

    override suspend fun provideWidgetData(
        context: Context,
        params: WearWidgetParams,
    ): WearWidgetData {
        val isSmall = params.containerType == ContainerInfo.CONTAINER_TYPE_SMALL
        val snap = WearStateStore.currentOrCached(context)
        return WearWidgetDocument(
            background = WearWidgetBrush.color(Color(0xFF0E161E).rc),
        ) {
            OpenHearWearWidgetContent(
                isLarge = !isSmall,
                snapshot = snap,
            )
        }
    }
}

@RemoteComposable
@Composable
fun OpenHearWearWidgetContent(
    isLarge: Boolean,
    snapshot: WearStateSnapshot?,
) {
    val openApp = rememberPendingIntentAction { ctx ->
        PendingIntent.getActivity(
            ctx,
            200,
            Intent(ctx, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
    val muteAction = rememberPendingIntentAction { ctx ->
        PendingIntent.getBroadcast(
            ctx,
            201,
            Intent(ctx, OpenHearWearWidgetReceiver::class.java).setAction(ACTION_WEAR_WIDGET_MUTE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
    val volDownAction = rememberPendingIntentAction { ctx ->
        PendingIntent.getBroadcast(
            ctx,
            202,
            Intent(ctx, OpenHearWearWidgetReceiver::class.java).setAction(ACTION_WEAR_WIDGET_VOL_DOWN),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
    val volUpAction = rememberPendingIntentAction { ctx ->
        PendingIntent.getBroadcast(
            ctx,
            203,
            Intent(ctx, OpenHearWearWidgetReceiver::class.java).setAction(ACTION_WEAR_WIDGET_VOL_UP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
    val nextProgAction = rememberPendingIntentAction { ctx ->
        PendingIntent.getBroadcast(
            ctx,
            204,
            Intent(ctx, OpenHearWearWidgetReceiver::class.java).setAction(ACTION_WEAR_WIDGET_NEXT_PROG),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    val leftPct = snapshot?.left?.batteryPercent?.let { "L $it%" } ?: "L —"
    val rightPct = snapshot?.right?.batteryPercent?.let { "R $it%" } ?: "R —"
    val muted = snapshot?.allMuted == true
    val title = when {
        snapshot == null -> "OpenHear"
        muted -> "MUTED"
        else -> snapshot.activeProgramName
    }
    val volText = snapshot?.let { if (it.allMuted) "Unmute" else "Vol ${it.volumeStep}" } ?: "Open"

    val inkColor = Color(0xFFFFFFFF).rc
    val mutedColor = Color(0xFFF87171).rc
    val tealColor = Color(0xFF26D0CE).rc
    val leftColor = Color(0xFF38BDF8).rc
    val rightColor = Color(0xFFF59E0B).rc
    val chipBg = Color(0xFF1E2B38).rc
    val chipBorder = Color(0xFF475D73).rc
    val volBg = if (muted) Color(0xFF4A1B1E).rc else Color(0xFF0D464B).rc
    val volBorder = if (muted) mutedColor else tealColor

    if (!isLarge) {
        // SMALL (WearWidgetDocument already applies host safe insets)
        RemoteRow(
            modifier = RemoteModifier
                .fillMaxSize()
                .padding(horizontal = 2.rdp)
                .clickable(openApp),
            horizontalArrangement = RemoteArrangement.SpaceBetween,
            verticalAlignment = RemoteAlignment.CenterVertically,
        ) {
            RemoteColumn(
                modifier = RemoteModifier.weight(1f.rf),
                verticalArrangement = RemoteArrangement.Center,
                horizontalAlignment = RemoteAlignment.Start,
            ) {
                RemoteRow(horizontalArrangement = RemoteArrangement.spacedBy(6.rdp)) {
                    RemoteText(text = leftPct.rs, color = leftColor, fontSize = 11.sp.asRemoteTextUnit(), fontWeight = RemoteFontWeight.SemiBold)
                    RemoteText(text = rightPct.rs, color = rightColor, fontSize = 11.sp.asRemoteTextUnit(), fontWeight = RemoteFontWeight.SemiBold)
                }
                RemoteText(
                    text = title.rs,
                    color = if (muted) mutedColor else inkColor,
                    fontSize = 13.sp.asRemoteTextUnit(),
                    fontWeight = RemoteFontWeight.Bold,
                    maxLines = 1,
                    overflow = RemoteTextOverflow.Ellipsis,
                    modifier = RemoteModifier.padding(top = 2.rdp),
                )
            }
            RemoteButton(
                onClick = if (snapshot != null) muteAction else openApp,
            ) {
                RemoteText(text = (if (muted) "On" else "Mute").rs)
            }
        }
    } else {
        // LARGE / TILE_COMPAT: WearWidgetDocument already applies host safe insets (~176x125dp usable).
        val btnShape = RemoteRoundedCornerShape(16.rdp)
        RemoteColumn(
            modifier = RemoteModifier
                .fillMaxSize()
                .clickable(openApp),
            verticalArrangement = RemoteArrangement.spacedBy(6.rdp),
            horizontalAlignment = RemoteAlignment.CenterHorizontally,
        ) {
            // Compact battery + active program header
            RemoteColumn(
                horizontalAlignment = RemoteAlignment.CenterHorizontally,
                verticalArrangement = RemoteArrangement.Center,
            ) {
                RemoteRow(
                    horizontalArrangement = RemoteArrangement.spacedBy(8.rdp),
                    verticalAlignment = RemoteAlignment.CenterVertically,
                ) {
                    RemoteText(
                        text = leftPct.rs,
                        color = leftColor,
                        fontSize = 11.sp.asRemoteTextUnit(),
                        fontWeight = RemoteFontWeight.SemiBold,
                    )
                    RemoteText(
                        text = "·".rs,
                        color = Color(0xFF9DB1C5).rc,
                        fontSize = 11.sp.asRemoteTextUnit(),
                    )
                    RemoteText(
                        text = rightPct.rs,
                        color = rightColor,
                        fontSize = 11.sp.asRemoteTextUnit(),
                        fontWeight = RemoteFontWeight.SemiBold,
                    )
                }
                RemoteText(
                    text = title.rs,
                    color = if (muted) mutedColor else tealColor,
                    fontSize = 13.sp.asRemoteTextUnit(),
                    fontWeight = RemoteFontWeight.Bold,
                    maxLines = 1,
                    overflow = RemoteTextOverflow.Ellipsis,
                )
            }

            // Big full-width volume / mute control row
            RemoteRow(
                modifier = RemoteModifier
                    .fillMaxWidth()
                    .weight(1.15f.rf),
                horizontalArrangement = RemoteArrangement.spacedBy(6.rdp),
                verticalAlignment = RemoteAlignment.CenterVertically,
            ) {
                RemoteBox(
                    modifier = RemoteModifier
                        .weight(1f.rf)
                        .fillMaxHeight()
                        .clip(btnShape)
                        .background(chipBg)
                        .border(1.2f.rdp, chipBorder, btnShape)
                        .clickable(volDownAction),
                    contentAlignment = RemoteAlignment.Center,
                ) {
                    RemoteText(
                        text = "−".rs,
                        color = inkColor,
                        fontSize = 20.sp.asRemoteTextUnit(),
                        fontWeight = RemoteFontWeight.Bold,
                    )
                }
                RemoteBox(
                    modifier = RemoteModifier
                        .weight(1.6f.rf)
                        .fillMaxHeight()
                        .clip(btnShape)
                        .background(volBg)
                        .border(1.5f.rdp, volBorder, btnShape)
                        .clickable(if (snapshot != null) muteAction else openApp),
                    contentAlignment = RemoteAlignment.Center,
                ) {
                    RemoteText(
                        text = volText.rs,
                        color = inkColor,
                        fontSize = 14.sp.asRemoteTextUnit(),
                        fontWeight = RemoteFontWeight.Bold,
                        maxLines = 1,
                        overflow = RemoteTextOverflow.Ellipsis,
                    )
                }
                RemoteBox(
                    modifier = RemoteModifier
                        .weight(1f.rf)
                        .fillMaxHeight()
                        .clip(btnShape)
                        .background(chipBg)
                        .border(1.2f.rdp, chipBorder, btnShape)
                        .clickable(volUpAction),
                    contentAlignment = RemoteAlignment.Center,
                ) {
                    RemoteText(
                        text = "+".rs,
                        color = inkColor,
                        fontSize = 20.sp.asRemoteTextUnit(),
                        fontWeight = RemoteFontWeight.Bold,
                    )
                }
            }

            // Full-width Next Program button
            RemoteBox(
                modifier = RemoteModifier
                    .fillMaxWidth()
                    .weight(0.85f.rf)
                    .clip(btnShape)
                    .background(Color(0xFF1A2633).rc)
                    .border(1.2f.rdp, tealColor, btnShape)
                    .clickable(nextProgAction),
                contentAlignment = RemoteAlignment.Center,
            ) {
                RemoteText(
                    text = "Next Program ›".rs,
                    color = tealColor,
                    fontSize = 12.sp.asRemoteTextUnit(),
                    fontWeight = RemoteFontWeight.SemiBold,
                    maxLines = 1,
                    overflow = RemoteTextOverflow.Ellipsis,
                )
            }
        }
    }
}

class OpenHearWearWidgetReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                when (intent.action) {
                    ACTION_WEAR_WIDGET_MUTE -> WearStateStore.sendCommand(context, WearCommand(WearCommand.TOGGLE_MUTE))
                    ACTION_WEAR_WIDGET_VOL_DOWN -> WearStateStore.sendCommand(context, WearCommand(WearCommand.STEP_VOLUME, intArg = -1))
                    ACTION_WEAR_WIDGET_VOL_UP -> WearStateStore.sendCommand(context, WearCommand(WearCommand.STEP_VOLUME, intArg = +1))
                    ACTION_WEAR_WIDGET_NEXT_PROG -> WearStateStore.sendCommand(context, WearCommand(WearCommand.NEXT_PROGRAM))
                }
                OpenHearWearWidget().triggerUpdateAll(context)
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
fun OpenHearWearWidgetSquirclePreview(
    @PreviewParameter(SquircleAllWidgetPreviewParams::class)
    params: WearWidgetParams,
) {
    WearWidgetPreview(OpenHearWearWidget(), params)
}

@Preview(
    name = "Round",
    device = "spec:width=1000dp,height=1000dp,dpi=320",
)
@Composable
fun OpenHearWearWidgetRoundPreview(
    @PreviewParameter(RoundAllWidgetPreviewParams::class)
    params: WearWidgetParams,
) {
    WearWidgetPreview(OpenHearWearWidget(), params)
}

@Preview(
    name = "Widget Preview Asset",
    device = "spec:width=1000dp,height=1000dp,dpi=320",
)
@Composable
fun OpenHearWearWidgetCatalogPreview(
    @PreviewParameter(RectangularAllWidgetPreviewParams::class)
    params: WearWidgetParams,
) {
    WearWidgetPreview(OpenHearWearWidget(), params)
}
