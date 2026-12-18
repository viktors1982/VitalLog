package com.vitallog.health.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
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
import com.vitallog.health.MainActivity
import com.vitallog.health.VitalLogApp
import com.vitallog.health.domain.RecoveryReadinessEngine
import java.util.Locale

class VitalLogGlanceWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val app = context.applicationContext as? VitalLogApp
        var readiness = 0
        var rmssdText = "-- ms"
        var rhrText = "-- bpm"
        var acwrText = "ACWR --"
        var hasData = false

        if (app != null) {
            runCatching {
                val repo = app.container.repository
                val settings = app.container.settingsRepository.getSnapshot()
                val report = RecoveryReadinessEngine.evaluate(
                    hrvSessions = repo.db.hrvSessionDao().getAll(),
                    vitals = repo.db.vitalMeasurementDao().getAll(),
                    sleepLogs = repo.db.sleepLogDao().getAll(),
                    externalLoadDays = repo.db.externalLoadDao().getAllAsc(),
                    targetSleepHours = settings.targetSleepHours,
                    flightExposures = repo.db.flightExposureDao().getAll()
                )
                hasData = report.hasEnoughData
                readiness = report.readinessScore
                report.latestRmssdMs?.let { rmssdText = String.format(Locale.US, "%.0f ms", it) }
                report.latestRhrBpm?.let { rhrText = String.format(Locale.US, "%.0f bpm", it) }
                if (report.coupling.ctlFitness > 0f || report.coupling.acwrRatio > 0f) {
                    acwrText = String.format(Locale.US, "ACWR %.2f", report.coupling.acwrRatio)
                }
            }
        }

        provideContent {
            VitalWidgetContent(
                hasData = hasData,
                readiness = readiness,
                rmssdText = rmssdText,
                rhrText = rhrText,
                acwrText = acwrText
            )
        }
    }

    companion object {
        suspend fun refreshAll(context: Context) {
            VitalLogGlanceWidget().updateAll(context)
        }
    }
}

@Composable
private fun VitalWidgetContent(
    hasData: Boolean,
    readiness: Int,
    rmssdText: String,
    rhrText: String,
    acwrText: String
) {
    val teal = ColorProvider(Color(0xFF14B8A6))
    val white = ColorProvider(Color(0xFFECF8F7))
    val muted = ColorProvider(Color(0xFF94A3B8))

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(Color(0xFF040D0D))
            .cornerRadius(20.dp)
            .padding(14.dp)
            .clickable(actionStartActivity<MainActivity>()),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "VitalLog",
                style = TextStyle(color = teal, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            )
            Spacer(modifier = GlanceModifier.defaultWeight())
            Text(
                text = "0 INTERNET",
                style = TextStyle(color = muted, fontSize = 10.sp)
            )
        }
        Spacer(modifier = GlanceModifier.height(8.dp))
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom
        ) {
            Text(
                text = if (hasData) "$readiness" else "--",
                style = TextStyle(color = white, fontSize = 32.sp, fontWeight = FontWeight.Bold)
            )
            Spacer(modifier = GlanceModifier.width(6.dp))
            Text(
                text = "/100",
                style = TextStyle(color = teal, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            )
            Spacer(modifier = GlanceModifier.defaultWeight())
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = "HRV $rmssdText",
                    style = TextStyle(color = white, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                )
                Text(
                    text = "RHR $rhrText · $acwrText",
                    style = TextStyle(color = muted, fontSize = 11.sp)
                )
            }
        }
    }
}

class VitalLogWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = VitalLogGlanceWidget()
}
