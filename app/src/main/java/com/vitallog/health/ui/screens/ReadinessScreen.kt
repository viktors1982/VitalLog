package com.vitallog.health.ui.screens

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Flight
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitallog.health.R
import com.vitallog.health.VitalLogContainer
import com.vitallog.health.data.prefs.VitalLogSettings
import com.vitallog.health.domain.ClinicalBiometricsEngine
import com.vitallog.health.domain.FlightLogParseOutcome
import com.vitallog.health.domain.FlightLogSynergyEngine
import com.vitallog.health.domain.MedicalVaultCryptoEngine
import com.vitallog.health.domain.RecoveryReadinessEngine
import com.vitallog.health.ui.components.CouplingQuadrantCanvas
import com.vitallog.health.ui.components.DualLineTrendCanvas
import com.vitallog.health.ui.components.FlightLogSynergyCard
import com.vitallog.health.ui.components.ReadinessRingGauge
import com.vitallog.health.ui.components.formatCabinStressDetail
import com.vitallog.health.ui.components.formatSignedTzHours
import com.vitallog.health.ui.components.rememberResumeTick
import com.vitallog.health.ui.fitnessTierLabelRes
import com.vitallog.health.ui.labelRes
import com.vitallog.health.ui.readinessFactorLabelRes
import com.vitallog.health.ui.symptomTriggerLabelRes
import com.vitallog.health.ui.theme.VitalColors
import com.vitallog.health.util.FormatUtils
import com.vitallog.health.widget.VitalLogGlanceWidget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

@Composable
fun ReadinessScreen(
    container: VitalLogContainer,
    onNavigateToHrvLab: () -> Unit,
    onNavigateToVitals: () -> Unit,
    onNavigateToSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val settings by container.settingsRepository.settingsFlow.collectAsStateWithLifecycle(VitalLogSettings())
    val hrvSessions by container.repository.hrvSessionsFlow.collectAsStateWithLifecycle(emptyList())
    val vitals by container.repository.vitalsFlow.collectAsStateWithLifecycle(emptyList())
    val sleepLogs by container.repository.sleepLogsFlow.collectAsStateWithLifecycle(emptyList())
    val loadDays by container.repository.externalLoadFlow.collectAsStateWithLifecycle(emptyList())
    val flightExposures by container.repository.flightExposuresFlow.collectAsStateWithLifecycle(emptyList())
    val resumeTick = rememberResumeTick()
    val flightLogInstalled = remember(resumeTick) { container.isFlightLogInstalled() }

    val flightLogFilePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val raw = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        MedicalVaultCryptoEngine.readBoundedVaultText(stream)
                    }
                }.getOrNull()
            }
            if (raw == null) {
                snackbarHostState.showSnackbar(context.getString(R.string.flight_synergy_read_error))
                return@launch
            }
            val outcome = withContext(Dispatchers.Default) { container.repository.importFlightLogJson(raw) }
            when (outcome) {
                is FlightLogParseOutcome.Success -> {
                    runCatching { VitalLogGlanceWidget.refreshAll(context) }
                    val rad12m = outcome.persistedRolling12mMicroSv
                        ?: FlightLogSynergyEngine.computeRadiationLedger(outcome.flights).rolling12mMicroSv
                    snackbarHostState.showSnackbar(
                        context.resources.getQuantityString(
                            R.plurals.flight_synergy_imported_toast,
                            outcome.flights.size,
                            outcome.flights.size,
                            rad12m
                        )
                    )
                }
                is FlightLogParseOutcome.Failure -> {
                    val errText = context.getString(outcome.error.labelRes())
                    snackbarHostState.showSnackbar(context.getString(R.string.flight_synergy_parse_error, errText))
                }
            }
        }
    }

    val report = remember(hrvSessions, vitals, sleepLogs, loadDays, flightExposures, settings.targetSleepHours, resumeTick) {
        RecoveryReadinessEngine.evaluate(
            hrvSessions = hrvSessions,
            vitals = vitals,
            sleepLogs = sleepLogs,
            externalLoadDays = loadDays,
            targetSleepHours = settings.targetSleepHours,
            flightExposures = flightExposures
        )
    }

    val cardioFitness = remember(settings.userAge, report.latestRhrBpm) {
        report.latestRhrBpm?.let { ClinicalBiometricsEngine.estimateCardioFitness(settings.userAge, it) }
    }

    val hrvSparkline = remember(hrvSessions) {
        hrvSessions.take(14).reversed().map { it.rmssdMs }
    }

    val tierColor = VitalColors.forReadiness(report.tier)
    val couplingColor = VitalColors.forCoupling(report.coupling.quadrant)

    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = VitalColors.TealBright
                    )
                    Text(
                        text = stringResource(R.string.readiness_title),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Surface(
                    shape = RoundedCornerShape(99.dp),
                    color = VitalColors.Teal.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, VitalColors.Teal.copy(alpha = 0.45f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Shield,
                            contentDescription = null,
                            tint = VitalColors.TealBright,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.zero_internet_badge),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = VitalColors.TealBright
                        )
                    }
                }
            }
        }

        // Main Readiness Gauge Card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    ReadinessRingGauge(
                        score = report.readinessScore,
                        hasData = report.hasEnoughData,
                        accentColor = tierColor,
                        tierLabel = stringResource(report.tier.labelRes()),
                        subtitle = stringResource(R.string.readiness_score_label)
                    )

                    if (!report.hasEnoughData) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = stringResource(R.string.readiness_empty_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (report.flightSynergy.circadianRecovery.active) {
                            val jl = report.flightSynergy.circadianRecovery
                            Spacer(Modifier.height(8.dp))
                            Surface(
                                color = VitalColors.Violet.copy(alpha = 0.14f),
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, VitalColors.Violet.copy(alpha = 0.45f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Filled.Public, null, tint = VitalColors.Violet, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = stringResource(
                                            R.string.flight_jetlag_active_detail,
                                            jl.flightRoute,
                                            formatSignedTzHours(jl.timezoneDeltaHours),
                                            stringResource(jl.direction.labelRes()),
                                            jl.remainingDays,
                                            jl.estimatedPhaseLagHours
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(onClick = onNavigateToHrvLab, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Filled.MonitorHeart, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.nav_hrv_lab))
                            }
                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        container.repository.seedDemoClinicalHistory()
                                        runCatching { VitalLogGlanceWidget.refreshAll(context) }
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(stringResource(R.string.readiness_seed_demo), fontSize = 12.sp)
                            }
                        }
                    } else {
                        Spacer(Modifier.height(8.dp))
                        Surface(
                            color = couplingColor.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, couplingColor.copy(alpha = 0.4f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Filled.Bolt, null, tint = couplingColor, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = stringResource(report.coupling.prescription.labelRes()),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }

                        if (report.flightSynergy.circadianRecovery.active) {
                            val jl = report.flightSynergy.circadianRecovery
                            Spacer(Modifier.height(8.dp))
                            Surface(
                                color = VitalColors.Violet.copy(alpha = 0.14f),
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, VitalColors.Violet.copy(alpha = 0.45f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Filled.Public, null, tint = VitalColors.Violet, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = stringResource(
                                            R.string.flight_jetlag_active_detail,
                                            jl.flightRoute,
                                            formatSignedTzHours(jl.timezoneDeltaHours),
                                            stringResource(jl.direction.labelRes()),
                                            jl.remainingDays,
                                            jl.estimatedPhaseLagHours
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(12.dp))
                        val fitnessTierText = cardioFitness?.let { stringResource(fitnessTierLabelRes(it.fitnessTier)) } ?: "—"
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                MetricPill(
                                    label = "HRV rMSSD",
                                    value = report.latestRmssdMs?.let { String.format(Locale.US, "%.0f ms", it) } ?: "--",
                                    sub = String.format(Locale.US, "z %+.2f", report.hrvZScore),
                                    accent = VitalColors.TealBright,
                                    modifier = Modifier.weight(1f)
                                )
                                MetricPill(
                                    label = "RHR",
                                    value = report.latestRhrBpm?.let { String.format(Locale.US, "%.0f bpm", it) } ?: "--",
                                    sub = String.format(Locale.US, "%+.1f", report.rhrDeltaBpm),
                                    accent = VitalColors.Cyan,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                MetricPill(
                                    label = stringResource(R.string.metric_sleep),
                                    value = report.latestSleepMin?.let { FormatUtils.formatDurationMin(it) } ?: "--",
                                    sub = cardioFitness?.let { String.format(Locale.US, "VO₂ %.0f", it.vo2MaxMlKgMin) } ?: "—",
                                    accent = VitalColors.Emerald,
                                    modifier = Modifier.weight(1f)
                                )
                                MetricPill(
                                    label = stringResource(R.string.readiness_vital_battery),
                                    value = "${report.vitalBatteryPct}%",
                                    sub = fitnessTierText,
                                    accent = VitalColors.Amber,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Illness / Stress Early Warning Radar
        item {
            val radar = report.symptomRadar
            val radarColor = when {
                radar.severityLevel == 2 -> VitalColors.Coral
                radar.severityLevel == 1 -> VitalColors.Amber
                radar.postFlightConfounderActive -> VitalColors.Sky
                else -> VitalColors.Emerald
            }
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                border = BorderStroke(1.dp, radarColor.copy(alpha = 0.45f))
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (radar.warningActive) Icons.Filled.WarningAmber else Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = radarColor,
                            modifier = Modifier.size(26.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.readiness_symptom_radar),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            val localizedTriggers = if (radar.warningActive) {
                                radar.triggers.map { stringResource(symptomTriggerLabelRes(it)) }.joinToString(" · ")
                            } else {
                                stringResource(R.string.readiness_symptom_clear)
                            }
                            Text(
                                text = localizedTriggers,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (radar.warningActive) radarColor else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    radar.postFlightConfounder?.let { cf ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = VitalColors.Amber.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, VitalColors.Amber.copy(alpha = 0.5f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Filled.Flight, null, tint = VitalColors.Amber, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(R.string.flight_confounder_badge),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = VitalColors.Amber
                                    )
                                }
                                val (elapsedH, _) = FlightLogSynergyEngine.complementaryConfounderHours(cf.hoursSinceLanding)
                                Text(
                                    text = if (radar.confoundedByTravel) {
                                        stringResource(R.string.flight_confounder_radar_note, cf.flightRoute, elapsedH)
                                    } else {
                                        stringResource(
                                            R.string.flight_confounder_radar_context,
                                            cf.flightRoute,
                                            elapsedH,
                                            formatCabinStressDetail(cf, settings.unitSystem)
                                        )
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }
        }

        // Direct VektorLog External x Internal Synergy Card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.readiness_vektorlog_synergy),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = stringResource(report.coupling.quadrant.labelRes()),
                                style = MaterialTheme.typography.labelMedium,
                                color = couplingColor,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                val pm = context.packageManager
                                val launch = pm.getLaunchIntentForPackage("com.vektorlog.gps")
                                    ?: pm.getLaunchIntentForPackage("com.vektorlog.gps.debug")
                                if (launch != null) {
                                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    runCatching { context.startActivity(launch) }
                                } else {
                                    onNavigateToSettings()
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.Filled.Explore, null, Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.readiness_open_vektorlog), fontSize = 11.sp)
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    CouplingQuadrantCanvas(
                        acwrRatio = report.coupling.acwrRatio,
                        hrvZScore = report.hrvZScore,
                        dotColor = couplingColor
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            String.format(Locale.US, "CTL %.1f", report.coupling.ctlFitness),
                            style = MaterialTheme.typography.labelMedium,
                            color = VitalColors.Emerald
                        )
                        Text(
                            String.format(Locale.US, "ATL %.1f", report.coupling.atlFatigue),
                            style = MaterialTheme.typography.labelMedium,
                            color = VitalColors.Amber
                        )
                        Text(
                            String.format(Locale.US, "TSB %+.1f", report.coupling.tsbForm),
                            style = MaterialTheme.typography.labelMedium,
                            color = VitalColors.Cyan
                        )
                        Text(
                            String.format(Locale.US, "ACWR %.2f", report.coupling.acwrRatio),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = couplingColor
                        )
                    }
                    if (report.coupling.last7DaysLoad > 0f || report.coupling.lag1LoadToHrvCorr != null) {
                        Spacer(Modifier.height(4.dp))
                        val load7Text = if (report.coupling.last7DaysLoad > 0f) {
                            stringResource(R.string.readiness_7d_load, report.coupling.last7DaysLoad.toInt())
                        } else null
                        val pairedText = if (report.coupling.pairedDaysCount > 0) {
                            stringResource(R.string.readiness_days_paired, report.coupling.pairedDaysCount)
                        } else null
                        val corrParts = buildList {
                            load7Text?.let { add(it) }
                            report.coupling.lag0LoadToHrvCorr?.let { add(String.format(Locale.US, "Lag0 r=%+.2f", it)) }
                            report.coupling.lag1LoadToHrvCorr?.let { add(String.format(Locale.US, "Lag1 r=%+.2f", it)) }
                            report.coupling.lag2LoadToHrvCorr?.let { add(String.format(Locale.US, "Lag2 r=%+.2f", it)) }
                            pairedText?.let { add(it) }
                        }.joinToString(" · ")
                        Text(
                            text = corrParts,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Direct FlightLog Offline Aviation × Physiology Synergy Card
        item {
            FlightLogSynergyCard(
                summary = report.flightSynergy,
                flightLogInstalled = flightLogInstalled,
                lastImportMs = settings.lastFlightLogImportMs,
                unitSystem = settings.unitSystem,
                onImportJson = { flightLogFilePicker.launch(arrayOf("application/json", "text/*", "*/*")) },
                onLoadDemo = {
                    scope.launch {
                        container.repository.importDemoFlightLog()
                        runCatching { VitalLogGlanceWidget.refreshAll(context) }
                        snackbarHostState.showSnackbar(context.getString(R.string.flight_synergy_demo_toast))
                    }
                },
                onClear = {
                    scope.launch {
                        container.repository.clearFlightLogExposures()
                        runCatching { VitalLogGlanceWidget.refreshAll(context) }
                        snackbarHostState.showSnackbar(context.getString(R.string.flight_synergy_cleared_toast))
                    }
                },
                onOpenFlightLog = {
                    container.getFlightLogLaunchIntent()?.let { launch ->
                        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        runCatching { context.startActivity(launch) }
                    }
                }
            )
        }

        // 14-day HRV Sparkline
        if (hrvSparkline.size >= 2) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "HRV rMSSD (14d)",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = String.format(
                                    Locale.US,
                                    "7d CV %.1f%% · SWC %.2f–%.2f",
                                    report.baseline.rolling7dCvPct,
                                    report.baseline.swcLowLnRmssd,
                                    report.baseline.swcHighLnRmssd
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = VitalColors.TealBright
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        DualLineTrendCanvas(primaryValues = hrvSparkline, primaryColor = VitalColors.TealBright)
                    }
                }
            }
        }

        // Multi-Factor Breakdown
        if (report.factors.isNotEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.readiness_factors_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        for (factor in report.factors) {
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "${stringResource(readinessFactorLabelRes(factor.key))} · ${factor.detailText}",
                                        style = MaterialTheme.typography.labelMedium,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${factor.score0to100}/100",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = VitalColors.TealBright
                                    )
                                }
                                LinearProgressIndicator(
                                    progress = { (factor.score0to100 / 100f).coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth().height(6.dp),
                                    color = VitalColors.Teal,
                                    trackColor = Color(0xFF132A2C)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Quick Actions Row
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(onClick = onNavigateToHrvLab, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.Favorite, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.hrv_start_capture), fontSize = 12.sp)
                }
                OutlinedButton(onClick = onNavigateToVitals, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.HealthAndSafety, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.readiness_quick_log), fontSize = 12.sp)
                }
            }
        }
        }
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter)
        )
    }
}

@Composable
private fun MetricPill(
    label: String,
    value: String,
    sub: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.25f))
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                sub,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
