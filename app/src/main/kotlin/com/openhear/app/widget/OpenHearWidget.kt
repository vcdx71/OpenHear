package com.openhear.app.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.openhear.app.MainActivity
import com.openhear.app.service.Cmd
import com.openhear.app.service.OpenHearService
import com.openhear.app.service.WearSyncBridge
import com.openhear.sync.WearStateSnapshot

class OpenHearWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snap = WearSyncBridge.buildSnapshot(context)
        provideContent {
            OpenHearWidgetContent(snap)
        }
    }

    companion object {
        suspend fun refreshAll(context: Context) {
            val mgr = GlanceAppWidgetManager(context)
            val ids = mgr.getGlanceIds(OpenHearWidget::class.java)
            val widget = OpenHearWidget()
            for (id in ids) widget.update(context, id)
        }
    }
}

class OpenHearWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = OpenHearWidget()
}

private val KEY_OP = ActionParameters.Key<String>("op")

class WidgetCommandCallback : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        when (parameters[KEY_OP]) {
            "vol_down" -> OpenHearService.send(Cmd.VolumeAll(-1))
            "vol_up" -> OpenHearService.send(Cmd.VolumeAll(+1))
            "mute" -> OpenHearService.send(Cmd.Mute())
            "next_prog" -> OpenHearService.send(Cmd.NextProgram)
        }
        OpenHearWidget().update(context, glanceId)
    }
}

@Composable
private fun OpenHearWidgetContent(snap: WearStateSnapshot) {
    val bg = ColorProvider(Color(0xFF0E161E))
    val chipBg = ColorProvider(Color(0xFF1A2734))
    val accentBg = ColorProvider(Color(0xFF0E3D42))
    val muteBg = ColorProvider(Color(0xFF521818))
    val ink = ColorProvider(Color(0xFFE6EDF3))
    val subtle = ColorProvider(Color(0xFF93A4B5))
    val teal = ColorProvider(Color(0xFF26D0CE))
    val leftCol = ColorProvider(Color(0xFF38BDF8))
    val rightCol = ColorProvider(Color(0xFFF59E0B))
    val coral = ColorProvider(Color(0xFFF87171))

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(bg)
            .cornerRadius(22.dp)
            .padding(14.dp)
            .clickable(actionStartActivity<MainActivity>()),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = GlanceModifier.defaultWeight()) {
                Text(
                    text = if (snap.demoMode) "OpenHear · Demo" else "OpenHear",
                    style = TextStyle(color = subtle, fontSize = 11.sp, fontWeight = FontWeight.Medium),
                )
                Text(
                    text = if (snap.allMuted) "MUTED" else snap.activeProgramName,
                    style = TextStyle(
                        color = if (snap.allMuted) coral else ink,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    maxLines = 1,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "L ${snap.left?.batteryPercent?.let { "$it%" } ?: "—"}",
                    style = TextStyle(color = leftCol, fontSize = 13.sp, fontWeight = FontWeight.Bold),
                )
                Spacer(GlanceModifier.width(8.dp))
                Text(
                    text = "R ${snap.right?.batteryPercent?.let { "$it%" } ?: "—"}",
                    style = TextStyle(color = rightCol, fontSize = 13.sp, fontWeight = FontWeight.Bold),
                )
            }
        }

        Spacer(GlanceModifier.height(10.dp))

        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WidgetPill("−", chipBg, ink, "vol_down", GlanceModifier.defaultWeight())
            Spacer(GlanceModifier.width(6.dp))
            WidgetPill(
                label = if (snap.allMuted) "Unmute" else "Vol ${snap.volumeStep}",
                bg = if (snap.allMuted) muteBg else accentBg,
                fg = if (snap.allMuted) coral else teal,
                op = "mute",
                modifier = GlanceModifier.defaultWeight(),
            )
            Spacer(GlanceModifier.width(6.dp))
            WidgetPill("+", chipBg, ink, "vol_up", GlanceModifier.defaultWeight())
            Spacer(GlanceModifier.width(6.dp))
            WidgetPill("Next ›", chipBg, teal, "next_prog", GlanceModifier.defaultWeight())
        }
    }
}

@Composable
private fun WidgetPill(
    label: String,
    bg: ColorProvider,
    fg: ColorProvider,
    op: String,
    modifier: GlanceModifier,
) {
    Box(
        modifier = modifier
            .height(38.dp)
            .background(bg)
            .cornerRadius(12.dp)
            .clickable(actionRunCallback<WidgetCommandCallback>(actionParametersOf(KEY_OP to op))),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = TextStyle(color = fg, fontSize = 13.sp, fontWeight = FontWeight.Bold),
            maxLines = 1,
        )
    }
}
