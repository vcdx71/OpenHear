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
import androidx.compose.remote.creation.compose.modifier.clickable
import androidx.compose.remote.creation.compose.modifier.fillMaxSize
import androidx.compose.remote.creation.compose.modifier.fillMaxWidth
import androidx.compose.remote.creation.compose.modifier.padding
import androidx.compose.remote.creation.compose.state.rc
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.remote.creation.compose.state.rs
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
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
        val isFullscreen = params.containerType == ContainerInfo.CONTAINER_TYPE_TILE_COMPAT
        val snap = WearStateStore.currentOrCached(context)
        return WearWidgetDocument(
            background = WearWidgetBrush.color(Color(0xFF0E161E).rc),
        ) {
            OpenHearWearWidgetContent(
                isLarge = !isSmall,
                isFullscreen = isFullscreen,
                snapshot = snap,
            )
        }
    }
}

@RemoteComposable
@Composable
fun OpenHearWearWidgetContent(
    isLarge: Boolean,
    isFullscreen: Boolean = false,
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

    val inkColor = Color(0xFFE6EDF3).rc
    val mutedColor = Color(0xFFF87171).rc
    val tealColor = Color(0xFF26D0CE).rc
    val leftColor = Color(0xFF38BDF8).rc
    val rightColor = Color(0xFFF59E0B).rc
    val chipBg = Color(0xFF1A2734).rc

    if (!isLarge) {
        // SMALL (224x84 dp) compact one-glance strip
        RemoteRow(
            modifier = RemoteModifier
                .fillMaxSize()
                .padding(horizontal = 10.rdp, vertical = 6.rdp)
                .clickable(openApp),
            horizontalArrangement = RemoteArrangement.SpaceBetween,
            verticalAlignment = RemoteAlignment.CenterVertically,
        ) {
            RemoteColumn(
                verticalArrangement = RemoteArrangement.Center,
                horizontalAlignment = RemoteAlignment.Start,
            ) {
                RemoteRow(horizontalArrangement = RemoteArrangement.spacedBy(6.rdp)) {
                    RemoteText(text = leftPct.rs, color = leftColor)
                    RemoteText(text = rightPct.rs, color = rightColor)
                }
                RemoteText(
                    text = title.rs,
                    color = if (muted) mutedColor else inkColor,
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
        // LARGE (232x144 dp) or FULLSCREEN round tile hearing aid control card
        RemoteColumn(
            modifier = RemoteModifier
                .fillMaxSize()
                .padding(
                    horizontal = if (isFullscreen) 18.rdp else 10.rdp,
                    vertical = if (isFullscreen) 24.rdp else 10.rdp,
                )
                .clickable(openApp),
            verticalArrangement = RemoteArrangement.Center,
            horizontalAlignment = RemoteAlignment.CenterHorizontally,
        ) {
            RemoteRow(
                horizontalArrangement = RemoteArrangement.spacedBy(10.rdp),
                verticalAlignment = RemoteAlignment.CenterVertically,
            ) {
                RemoteText(text = leftPct.rs, color = leftColor)
                RemoteText(text = "·".rs, color = inkColor)
                RemoteText(text = rightPct.rs, color = rightColor)
            }

            RemoteText(
                text = title.rs,
                color = if (muted) mutedColor else tealColor,
                modifier = RemoteModifier.padding(top = 3.rdp, bottom = 6.rdp),
            )

            RemoteRow(
                horizontalArrangement = RemoteArrangement.spacedBy(6.rdp),
                verticalAlignment = RemoteAlignment.CenterVertically,
            ) {
                RemoteBox(
                    modifier = RemoteModifier
                        .background(chipBg)
                        .padding(horizontal = 12.rdp, vertical = 6.rdp)
                        .clickable(volDownAction),
                    contentAlignment = RemoteAlignment.Center,
                ) {
                    RemoteText(text = "−".rs, color = inkColor)
                }
                RemoteButton(
                    onClick = if (snapshot != null) muteAction else openApp,
                ) {
                    RemoteText(text = volText.rs)
                }
                RemoteBox(
                    modifier = RemoteModifier
                        .background(chipBg)
                        .padding(horizontal = 12.rdp, vertical = 6.rdp)
                        .clickable(volUpAction),
                    contentAlignment = RemoteAlignment.Center,
                ) {
                    RemoteText(text = "+".rs, color = inkColor)
                }
            }

            RemoteBox(
                modifier = RemoteModifier
                    .padding(top = 6.rdp)
                    .background(chipBg)
                    .padding(horizontal = 12.rdp, vertical = 4.rdp)
                    .clickable(nextProgAction),
                contentAlignment = RemoteAlignment.Center,
            ) {
                RemoteText(text = "Next Program ›".rs, color = tealColor)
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
