package com.vitallog.health.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitallog.health.R
import com.vitallog.health.VitalLogContainer
import com.vitallog.health.data.model.DataSourceType
import com.vitallog.health.data.model.UnitSystem
import com.vitallog.health.data.model.VitalType
import com.vitallog.health.data.prefs.VitalLogSettings
import com.vitallog.health.domain.ClinicalBiometricsEngine
import com.vitallog.health.domain.FlightLogSynergyEngine
import com.vitallog.health.domain.SleepAnalyticsEngine
import com.vitallog.health.ui.bmiCategoryLabelRes
import com.vitallog.health.ui.components.CircadianJetLagPill
import com.vitallog.health.ui.components.DualLineTrendCanvas
import com.vitallog.health.ui.components.SleepStageStackedChart
import com.vitallog.health.ui.components.rememberResumeTick
import com.vitallog.health.ui.fitnessTierLabelRes
import com.vitallog.health.ui.hrZoneLabelRes
import com.vitallog.health.ui.labelRes
import com.vitallog.health.ui.spo2StatusLabelRes
import com.vitallog.health.ui.temperatureStatusLabelRes
import com.vitallog.health.ui.theme.VitalColors
import com.vitallog.health.util.FormatUtils
import com.vitallog.health.widget.VitalLogGlanceWidget
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.Locale

private enum class VitalDialogKind {
    NONE, BP, SPO2, TEMP, WEIGHT, SLEEP, LOAD
}

@Composable
fun VitalsTrendsScreen(
    container: VitalLogContainer,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by container.settingsRepository.settingsFlow.collectAsStateWithLifecycle(VitalLogSettings())
    val hrvSessions by container.repository.hrvSessionsFlow.collectAsStateWithLifecycle(emptyList())
    val vitals by container.repository.vitalsFlow.collectAsStateWithLifecycle(emptyList())
    val sleepLogs by container.repository.sleepLogsFlow.collectAsStateWithLifecycle(emptyList())
    val loadDays by container.repository.externalLoadFlow.collectAsStateWithLifecycle(emptyList())
    val flightExposures by container.repository.flightExposuresFlow.collectAsStateWithLifecycle(emptyList())
    val resumeTick = rememberResumeTick()
    val flightSynergy = remember(flightExposures, resumeTick) {
        FlightLogSynergyEngine.evaluate(flightExposures)
    }

    val effectiveRhr = remember(vitals, hrvSessions) {
        vitals.firstOrNull { it.type == VitalType.RESTING_HR && it.primaryValue > 0f }?.primaryValue
            ?: hrvSessions.firstOrNull { it.meanHrBpm > 0f }?.meanHrBpm
            ?: 58f
    }
    val cardioFitness = remember(settings.userAge, effectiveRhr) {
        ClinicalBiometricsEngine.estimateCardioFitness(settings.userAge, effectiveRhr)
    }
    val hrZones = remember(settings.userAge, effectiveRhr) {
        ClinicalBiometricsEngine.computeKarvonenZones(settings.userAge, effectiveRhr)
    }

    var selectedTab by remember { mutableIntStateOf(0) }
    var activeDialog by remember { mutableStateOf(VitalDialogKind.NONE) }

    val bpSummary = remember(vitals) { ClinicalBiometricsEngine.summarizeBloodPressure(vitals) }
    val spo2Summary = remember(vitals) { ClinicalBiometricsEngine.summarizeSpo2(vitals) }
    val bodySummary = remember(vitals, settings.userHeightCm, settings.userAge, settings.biologicalSex) {
        ClinicalBiometricsEngine.summarizeBodyMetrics(
            vitals,
            settings.userHeightCm,
            settings.userAge,
            settings.biologicalSex
        )
    }
    val sleepSummary = remember(sleepLogs, settings.targetSleepHours, flightSynergy.circadianRecovery) {
        SleepAnalyticsEngine.summarize(
            logs = sleepLogs,
            targetHours = settings.targetSleepHours,
            activeJetLag = flightSynergy.circadianRecovery
        )
    }

    val bpReadings = remember(vitals) { vitals.filter { it.type == VitalType.BLOOD_PRESSURE } }
    val spo2Readings = remember(vitals) { vitals.filter { it.type == VitalType.SPO2 } }
    val tempReadings = remember(vitals) { vitals.filter { it.type == VitalType.BODY_TEMP } }
    val weightReadings = remember(vitals) { vitals.filter { it.type == VitalType.WEIGHT } }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                text = stringResource(R.string.vitals_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = VitalColors.TealBright
            )
        }

        item {
            val tabs = listOf(
                stringResource(R.string.vitals_tab_bp),
                stringResource(R.string.vitals_tab_oxygen),
                stringResource(R.string.vitals_tab_body),
                stringResource(R.string.vitals_tab_sleep),
                stringResource(R.string.vitals_tab_synergy)
            )
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                tabs.forEachIndexed { idx, title ->
                    FilterChip(
                        selected = selectedTab == idx,
                        onClick = { selectedTab = idx },
                        label = { Text(title, fontSize = 12.sp) }
                    )
                }
            }
        }

        when (selectedTab) {
            0 -> { // Blood Pressure
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(stringResource(R.string.vitals_tab_bp), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Button(
                                    onClick = { activeDialog = VitalDialogKind.BP },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                                ) {
                                    Icon(Icons.Filled.Add, null)
                                    Spacer(Modifier.width(4.dp))
                                    Text(stringResource(R.string.action_add), fontSize = 12.sp)
                                }
                            }
                            if (bpSummary != null) {
                                val catColor = VitalColors.forBloodPressure(bpSummary.category)
                                Text(
                                    text = String.format(Locale.US, "%.0f / %.0f mmHg", bpSummary.latestSystolic, bpSummary.latestDiastolic),
                                    style = MaterialTheme.typography.headlineMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = catColor
                                )
                                Text(
                                    text = stringResource(bpSummary.category.labelRes()),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = catColor
                                )
                                Text(
                                    text = String.format(
                                        Locale.US,
                                        "MAP %.0f · PP %.0f · 7d Avg %.0f/%.0f mmHg%s",
                                        bpSummary.latestMapMmHg,
                                        bpSummary.pulsePressureMmHg,
                                        bpSummary.avg7dSystolic,
                                        bpSummary.avg7dDiastolic,
                                        bpSummary.ratePressureProduct?.let { " · RPP $it" }.orEmpty()
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (bpSummary.morningAvgSystolic != null || bpSummary.eveningAvgSystolic != null) {
                                    val amPm = buildList {
                                        bpSummary.morningAvgSystolic?.let { add(String.format(Locale.US, "AM %.0f", it)) }
                                        bpSummary.eveningAvgSystolic?.let { add(String.format(Locale.US, "PM %.0f", it)) }
                                    }.joinToString(" · ")
                                    Text(
                                        text = "$amPm mmHg (${stringResource(R.string.vitals_readings_count, bpSummary.readingCount)})",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = VitalColors.Cyan
                                    )
                                }
                                if (bpSummary.irregularPulseCount30d > 0) {
                                    Text(
                                        text = "${stringResource(R.string.vitals_bp_irregular_alert)}: ${bpSummary.irregularPulseCount30d}",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = VitalColors.Coral
                                    )
                                }
                                if (bpReadings.size >= 2) {
                                    val rev = bpReadings.take(14).reversed()
                                    DualLineTrendCanvas(
                                        primaryValues = rev.map { it.primaryValue },
                                        secondaryValues = rev.map { it.secondaryValue ?: 75f },
                                        primaryColor = VitalColors.Coral,
                                        secondaryColor = VitalColors.TealBright
                                    )
                                }
                            } else {
                                Text(stringResource(R.string.status_no_data), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                items(bpReadings.take(25), key = { it.id }) { item ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = String.format(
                                        Locale.US,
                                        "%.0f / %.0f mmHg%s",
                                        item.primaryValue,
                                        item.secondaryValue ?: 0f,
                                        item.tertiaryValue?.let { String.format(Locale.US, " · %.0f bpm", it) }.orEmpty()
                                    ),
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    "${FormatUtils.formatTimestampShort(item.timestampMs)} · ${item.source.name}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = {
                                scope.launch {
                                    container.repository.deleteVital(item.id)
                                    runCatching { VitalLogGlanceWidget.refreshAll(context) }
                                }
                            }) {
                                Icon(Icons.Filled.DeleteOutline, contentDescription = stringResource(R.string.action_delete))
                            }
                        }
                    }
                }
            }

            1 -> { // SpO2 & Temperature
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { activeDialog = VitalDialogKind.SPO2 }, modifier = Modifier.weight(1f)) {
                                    Text(stringResource(R.string.log_spo2), fontSize = 12.sp)
                                }
                                OutlinedButton(onClick = { activeDialog = VitalDialogKind.TEMP }, modifier = Modifier.weight(1f)) {
                                    Text(stringResource(R.string.log_temp), fontSize = 12.sp)
                                }
                            }
                            if (spo2Summary != null) {
                                val spo2Label = stringResource(spo2StatusLabelRes(spo2Summary.statusCode))
                                Text(
                                    text = String.format(
                                        Locale.US,
                                        "SpO₂ %.0f%% (Avg %.1f%% · Min %.0f%% · %s)",
                                        spo2Summary.latestSpo2Pct,
                                        spo2Summary.avgSpo2Pct,
                                        spo2Summary.minSpo2Pct,
                                        spo2Label
                                    ),
                                    fontWeight = FontWeight.Bold,
                                    color = VitalColors.Cyan
                                )
                            }
                            tempReadings.firstOrNull()?.let { t ->
                                val status = ClinicalBiometricsEngine.classifyTemperatureC(t.primaryValue)
                                val tempLabel = stringResource(temperatureStatusLabelRes(status))
                                Text(
                                    text = "${FormatUtils.formatTemperature(t.primaryValue, settings.unitSystem)} · $tempLabel",
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (status == "NORMAL") VitalColors.TealBright else VitalColors.Amber
                                )
                            }
                        }
                    }
                }
                items((spo2Readings + tempReadings).sortedByDescending { it.timestampMs }.take(25), key = { it.id }) { item ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                val valText = if (item.type == VitalType.BODY_TEMP) {
                                    "Temp · ${FormatUtils.formatTemperature(item.primaryValue, settings.unitSystem)}"
                                } else {
                                    String.format(Locale.US, "SpO₂ · %.0f%%", item.primaryValue)
                                }
                                Text(valText, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "${FormatUtils.formatTimestampShort(item.timestampMs)} · ${item.source.name}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = {
                                scope.launch {
                                    container.repository.deleteVital(item.id)
                                    runCatching { VitalLogGlanceWidget.refreshAll(context) }
                                }
                            }) {
                                Icon(Icons.Filled.DeleteOutline, contentDescription = stringResource(R.string.action_delete))
                            }
                        }
                    }
                }
            }

            2 -> { // Weight & BMR
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(stringResource(R.string.vitals_tab_body), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Button(onClick = { activeDialog = VitalDialogKind.WEIGHT }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                                    Text(stringResource(R.string.action_add), fontSize = 12.sp)
                                }
                            }
                            if (bodySummary != null) {
                                Text(
                                    text = FormatUtils.formatWeight(bodySummary.latestWeightKg, settings.unitSystem),
                                    style = MaterialTheme.typography.headlineMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = VitalColors.TealBright
                                )
                                Text(
                                    text = "7d EWMA ${FormatUtils.formatWeight(bodySummary.ewmaWeightKg, settings.unitSystem)} (${FormatUtils.formatWeightDelta(bodySummary.weeklyDeltaKg, settings.unitSystem)})",
                                    style = MaterialTheme.typography.bodySmall
                                )
                                val bmiLabel = stringResource(bmiCategoryLabelRes(bodySummary.bmiCategory))
                                Text(
                                    text = String.format(
                                        Locale.US,
                                        "BMI %.1f (%s) · BMR %d kcal · TDEE %d–%d kcal",
                                        bodySummary.bmi,
                                        bmiLabel,
                                        bodySummary.bmrKcal,
                                        bodySummary.tdeeLightKcal,
                                        bodySummary.tdeeModerateKcal
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (bodySummary.trendPoints.size >= 2) {
                                    val pts = bodySummary.trendPoints.takeLast(21)
                                    DualLineTrendCanvas(
                                        primaryValues = pts.map { it.ewmaKg },
                                        secondaryValues = pts.map { it.rawKg },
                                        primaryColor = VitalColors.TealBright,
                                        secondaryColor = VitalColors.Slate
                                    )
                                }
                            } else {
                                Text(stringResource(R.string.status_no_data), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.vitals_karvonen_title),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            val tierLabel = stringResource(fitnessTierLabelRes(cardioFitness.fitnessTier))
                            Text(
                                text = String.format(
                                    Locale.US,
                                    "VO₂max %.1f mL/kg/min (%s) · HRmax %d · RHR %.0f bpm",
                                    cardioFitness.vo2MaxMlKgMin,
                                    tierLabel,
                                    cardioFitness.estimatedHrMaxBpm,
                                    effectiveRhr
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                color = VitalColors.TealBright
                            )
                            for (z in hrZones) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "${stringResource(hrZoneLabelRes(z.zone))} (${z.pctLow}–${z.pctHigh}%)",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = "${z.minBpm}–${z.maxBpm} bpm",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = when (z.zone) {
                                            1 -> VitalColors.Cyan
                                            2 -> VitalColors.Emerald
                                            3 -> VitalColors.TealBright
                                            4 -> VitalColors.Amber
                                            else -> VitalColors.Coral
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
                items(weightReadings.take(20), key = { it.id }) { item ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(FormatUtils.formatWeight(item.primaryValue, settings.unitSystem), fontWeight = FontWeight.SemiBold)
                                Text(
                                    "${FormatUtils.formatTimestampShort(item.timestampMs)} · ${item.source.name}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = {
                                scope.launch {
                                    container.repository.deleteVital(item.id)
                                    runCatching { VitalLogGlanceWidget.refreshAll(context) }
                                }
                            }) {
                                Icon(Icons.Filled.DeleteOutline, contentDescription = stringResource(R.string.action_delete))
                            }
                        }
                    }
                }
            }

            3 -> { // Sleep Architecture
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(stringResource(R.string.vitals_tab_sleep), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Button(onClick = { activeDialog = VitalDialogKind.SLEEP }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                                    Text(stringResource(R.string.action_add), fontSize = 12.sp)
                                }
                            }
                            if (sleepSummary != null) {
                                Text(
                                    text = "Score ${sleepSummary.latestNightScore}/100 · Avg ${FormatUtils.formatDurationMin(sleepSummary.avgDurationMin7d)}",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = VitalColors.TealBright
                                )
                                Text(
                                    text = String.format(
                                        Locale.US,
                                        "Eff %.0f%% · Deep %.0f%% · REM %.0f%% · 14d Debt %.1f h · Regularity %d/100",
                                        sleepSummary.avgEfficiencyPct,
                                        sleepSummary.avgDeepPct,
                                        sleepSummary.avgRemPct,
                                        sleepSummary.sleepDebt14dHours,
                                        sleepSummary.bedtimeRegularityScore
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "${stringResource(R.string.vitals_circadian_window)}: ${stringResource(R.string.vitals_circadian_detail, sleepSummary.optimalBedtimeHourMin, sleepSummary.caffeineCutoffHourMin)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = VitalColors.Cyan
                                )
                                sleepSummary.activeJetLag?.let { jetLag ->
                                    CircadianJetLagPill(jetLag = jetLag, showGuidanceTip = true)
                                }
                                SleepStageStackedChart(nights = sleepLogs)
                            } else {
                                if (flightSynergy.circadianRecovery.active) {
                                    CircadianJetLagPill(jetLag = flightSynergy.circadianRecovery, showGuidanceTip = true)
                                }
                                Text(stringResource(R.string.status_no_data), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                items(sleepLogs.take(20), key = { it.id }) { night ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    "${FormatUtils.formatDurationMin(night.totalSleepMin)} (Deep ${night.deepMin}m · REM ${night.remMin}m)",
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    "${FormatUtils.formatDateShort(night.endTimeMs)} · ${night.source.name}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = {
                                scope.launch {
                                    container.repository.deleteSleepLog(night.id)
                                    runCatching { VitalLogGlanceWidget.refreshAll(context) }
                                }
                            }) {
                                Icon(Icons.Filled.DeleteOutline, contentDescription = stringResource(R.string.action_delete))
                            }
                        }
                    }
                }
            }

            else -> { // VektorLog External Load
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("VektorLog CTL / ATL / TSB", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Button(onClick = { activeDialog = VitalDialogKind.LOAD }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                                    Text(stringResource(R.string.log_load), fontSize = 11.sp)
                                }
                            }
                            val ordered = loadDays.sortedBy { it.dateIso }.takeLast(28)
                            if (ordered.size >= 2) {
                                val latest = ordered.last()
                                Text(
                                    text = String.format(
                                        Locale.US,
                                        "CTL %.1f · ATL %.1f · TSB %+.1f · ACWR %.2f",
                                        latest.ctlFitness,
                                        latest.atlFatigue,
                                        latest.tsbForm,
                                        latest.acwrRatio
                                    ),
                                    fontWeight = FontWeight.Bold,
                                    color = VitalColors.TealBright
                                )
                                DualLineTrendCanvas(
                                    primaryValues = ordered.map { it.ctlFitness },
                                    secondaryValues = ordered.map { it.atlFatigue },
                                    primaryColor = VitalColors.Emerald,
                                    secondaryColor = VitalColors.Amber
                                )
                            } else {
                                Text(stringResource(R.string.status_no_data), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                items(loadDays.take(21), key = { it.dateIso }) { day ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text(day.dateIso, fontWeight = FontWeight.SemiBold)
                                Text(
                                    String.format(Locale.US, "Load %.0f · CTL %.1f · ATL %.1f · ACWR %.2f", day.dailyLoad, day.ctlFitness, day.atlFatigue, day.acwrRatio),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                day.source.name,
                                style = MaterialTheme.typography.labelSmall,
                                color = VitalColors.TealBright
                            )
                        }
                    }
                }
            }
        }
    }

    // Quick Entry Dialogs
    when (activeDialog) {
        VitalDialogKind.BP -> {
            var sys by remember { mutableStateOf("118") }
            var dia by remember { mutableStateOf("76") }
            var pulse by remember { mutableStateOf("60") }
            AlertDialog(
                onDismissRequest = { activeDialog = VitalDialogKind.NONE },
                title = { Text(stringResource(R.string.log_bp)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(sys, { sys = it }, label = { Text(stringResource(R.string.field_systolic)) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                        OutlinedTextField(dia, { dia = it }, label = { Text(stringResource(R.string.field_diastolic)) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                        OutlinedTextField(pulse, { pulse = it }, label = { Text(stringResource(R.string.field_pulse)) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    }
                },
                confirmButton = {
                    Button(onClick = {
                        val s = FormatUtils.parseLocaleFloat(sys)
                        val d = FormatUtils.parseLocaleFloat(dia)
                        if (s != null && d != null && s in 50f..280f && d in 30f..180f && s > d) {
                            scope.launch {
                                container.repository.saveVital(
                                    type = VitalType.BLOOD_PRESSURE,
                                    primaryValue = s,
                                    secondaryValue = d,
                                    tertiaryValue = FormatUtils.parseLocaleFloat(pulse)?.takeIf { it in 25f..240f },
                                    unit = "mmHg",
                                    source = DataSourceType.MANUAL
                                )
                                runCatching { VitalLogGlanceWidget.refreshAll(context) }
                            }
                            activeDialog = VitalDialogKind.NONE
                        }
                    }) { Text(stringResource(R.string.action_save)) }
                },
                dismissButton = { TextButton(onClick = { activeDialog = VitalDialogKind.NONE }) { Text(stringResource(R.string.action_cancel)) } }
            )
        }
        VitalDialogKind.SPO2 -> {
            var spo2 by remember { mutableStateOf("98") }
            AlertDialog(
                onDismissRequest = { activeDialog = VitalDialogKind.NONE },
                title = { Text(stringResource(R.string.log_spo2)) },
                text = {
                    OutlinedTextField(spo2, { spo2 = it }, label = { Text("SpO₂ (%)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                },
                confirmButton = {
                    Button(onClick = {
                        val v = FormatUtils.parseLocaleFloat(spo2)
                        if (v != null && v in 60f..100f) {
                            scope.launch {
                                container.repository.saveVital(VitalType.SPO2, v, unit = "%", source = DataSourceType.MANUAL)
                                runCatching { VitalLogGlanceWidget.refreshAll(context) }
                            }
                            activeDialog = VitalDialogKind.NONE
                        }
                    }) { Text(stringResource(R.string.action_save)) }
                },
                dismissButton = { TextButton(onClick = { activeDialog = VitalDialogKind.NONE }) { Text(stringResource(R.string.action_cancel)) } }
            )
        }
        VitalDialogKind.TEMP -> {
            val isImperial = settings.unitSystem == UnitSystem.IMPERIAL
            var temp by remember(isImperial) { mutableStateOf(if (isImperial) "97.9" else "36.6") }
            AlertDialog(
                onDismissRequest = { activeDialog = VitalDialogKind.NONE },
                title = { Text(stringResource(R.string.log_temp)) },
                text = {
                    OutlinedTextField(
                        temp,
                        { temp = it },
                        label = { Text(stringResource(if (isImperial) R.string.field_temp_f else R.string.field_temp_c)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                    )
                },
                confirmButton = {
                    Button(onClick = {
                        val raw = FormatUtils.parseLocaleFloat(temp)
                        val celsius = raw?.let { if (isImperial) (it - 32f) * 5f / 9f else it }
                        if (celsius != null && celsius in 33f..43f) {
                            scope.launch {
                                container.repository.saveVital(VitalType.BODY_TEMP, celsius, unit = "°C", source = DataSourceType.MANUAL)
                                runCatching { VitalLogGlanceWidget.refreshAll(context) }
                            }
                            activeDialog = VitalDialogKind.NONE
                        }
                    }) { Text(stringResource(R.string.action_save)) }
                },
                dismissButton = { TextButton(onClick = { activeDialog = VitalDialogKind.NONE }) { Text(stringResource(R.string.action_cancel)) } }
            )
        }
        VitalDialogKind.WEIGHT -> {
            val isImperial = settings.unitSystem == UnitSystem.IMPERIAL
            var wt by remember(isImperial) { mutableStateOf(if (isImperial) "165.0" else "75.0") }
            AlertDialog(
                onDismissRequest = { activeDialog = VitalDialogKind.NONE },
                title = { Text(stringResource(R.string.log_weight)) },
                text = {
                    OutlinedTextField(
                        wt,
                        { wt = it },
                        label = { Text(stringResource(if (isImperial) R.string.field_weight_lb else R.string.field_weight_kg)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                    )
                },
                confirmButton = {
                    Button(onClick = {
                        val raw = FormatUtils.parseLocaleFloat(wt)
                        val kg = raw?.let { if (isImperial) it * 0.45359237f else it }
                        if (kg != null && kg in 20f..350f) {
                            scope.launch {
                                container.repository.saveVital(VitalType.WEIGHT, kg, unit = "kg", source = DataSourceType.MANUAL)
                                runCatching { VitalLogGlanceWidget.refreshAll(context) }
                            }
                            activeDialog = VitalDialogKind.NONE
                        }
                    }) { Text(stringResource(R.string.action_save)) }
                },
                dismissButton = { TextButton(onClick = { activeDialog = VitalDialogKind.NONE }) { Text(stringResource(R.string.action_cancel)) } }
            )
        }
        VitalDialogKind.SLEEP -> {
            var totalH by remember { mutableStateOf("7.5") }
            var deepM by remember { mutableStateOf("95") }
            var remM by remember { mutableStateOf("105") }
            AlertDialog(
                onDismissRequest = { activeDialog = VitalDialogKind.NONE },
                title = { Text(stringResource(R.string.log_sleep)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(totalH, { totalH = it }, label = { Text(stringResource(R.string.field_total_sleep_h)) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                        OutlinedTextField(deepM, { deepM = it }, label = { Text(stringResource(R.string.field_deep_min)) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                        OutlinedTextField(remM, { remM = it }, label = { Text(stringResource(R.string.field_rem_min)) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    }
                },
                confirmButton = {
                    Button(onClick = {
                        val hrs = FormatUtils.parseLocaleFloat(totalH)
                        if (hrs != null && hrs in 1f..18f) {
                            val totalMin = (hrs * 60f).toInt()
                            val d = (deepM.trim().toIntOrNull() ?: 0).coerceIn(0, totalMin)
                            val r = (remM.trim().toIntOrNull() ?: 0).coerceIn(0, (totalMin - d).coerceAtLeast(0))
                            val l = (totalMin - d - r).coerceAtLeast(0)
                            val end = System.currentTimeMillis()
                            val start = end - (totalMin + 15) * 60_000L
                            scope.launch {
                                container.repository.saveSleepLog(start, end, totalMin, d, r, l, 15)
                                runCatching { VitalLogGlanceWidget.refreshAll(context) }
                            }
                            activeDialog = VitalDialogKind.NONE
                        }
                    }) { Text(stringResource(R.string.action_save)) }
                },
                dismissButton = { TextButton(onClick = { activeDialog = VitalDialogKind.NONE }) { Text(stringResource(R.string.action_cancel)) } }
            )
        }
        VitalDialogKind.LOAD -> {
            var load by remember { mutableStateOf("75") }
            var mins by remember { mutableStateOf("55") }
            AlertDialog(
                onDismissRequest = { activeDialog = VitalDialogKind.NONE },
                title = { Text(stringResource(R.string.log_load)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(load, { load = it }, label = { Text(stringResource(R.string.field_daily_load)) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                        OutlinedTextField(mins, { mins = it }, label = { Text(stringResource(R.string.field_active_min)) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    }
                },
                confirmButton = {
                    Button(onClick = {
                        val l = FormatUtils.parseLocaleFloat(load)
                        if (l != null && l in 0f..600f) {
                            scope.launch {
                                container.repository.saveManualExternalLoad(
                                    date = LocalDate.now(),
                                    dailyLoad = l,
                                    activeMinutes = mins.trim().toIntOrNull()?.coerceIn(0, 1440) ?: 0
                                )
                                runCatching { VitalLogGlanceWidget.refreshAll(context) }
                            }
                            activeDialog = VitalDialogKind.NONE
                        }
                    }) { Text(stringResource(R.string.action_save)) }
                },
                dismissButton = { TextButton(onClick = { activeDialog = VitalDialogKind.NONE }) { Text(stringResource(R.string.action_cancel)) } }
            )
        }
        VitalDialogKind.NONE -> Unit
    }
}
