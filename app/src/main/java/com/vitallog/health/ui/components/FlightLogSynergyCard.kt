package com.vitallog.health.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AirplanemodeActive
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Flight
import androidx.compose.material.icons.filled.FlightLand
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.vitallog.health.R
import com.vitallog.health.data.model.UnitSystem
import com.vitallog.health.domain.CircadianRecoveryStatus
import com.vitallog.health.domain.CircadianShiftDirection
import com.vitallog.health.domain.FlightLogSynergyEngine
import com.vitallog.health.domain.FlightSynergySummary
import com.vitallog.health.domain.PostFlightConfounderStatus
import com.vitallog.health.ui.labelRes
import com.vitallog.health.ui.theme.VitalColors
import com.vitallog.health.util.FormatUtils
import java.util.Locale

private const val FEET_PER_METER = 3.2808399

/**
 * Increments whenever the host lifecycle resumes so time-windowed calculations (48h confounder,
 * circadian recovery remaining) and PackageManager app-installed checks refresh after returning
 * from background or installing FlightLog.
 */
@Composable
fun rememberResumeTick(): Int {
    val lifecycleOwner = LocalLifecycleOwner.current
    var tick by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                tick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    return tick
}

fun formatSignedTzHours(delta: Double): String {
    val rounded = kotlin.math.round(delta * 10.0) / 10.0
    return if (rounded == kotlin.math.floor(rounded)) {
        String.format(Locale.US, "%+.0fh", rounded)
    } else {
        String.format(Locale.US, "%+.1fh", rounded)
    }
}

@Composable
fun formatCabinStressDetail(
    confounder: PostFlightConfounderStatus,
    unitSystem: UnitSystem = UnitSystem.METRIC
): String {
    val cabinAltStr = if (confounder.maxCabinAltitudeM >= 100.0) {
        when (unitSystem) {
            UnitSystem.METRIC -> stringResource(R.string.flight_cabin_alt_metric, confounder.maxCabinAltitudeM)
            UnitSystem.IMPERIAL -> stringResource(R.string.flight_cabin_alt_imperial, confounder.maxCabinAltitudeM * FEET_PER_METER)
        }
    } else null
    val fallbackWindow = stringResource(R.string.flight_confounder_window_fallback)
    val parts = buildList {
        if (cabinAltStr != null) add(cabinAltStr)
        if (confounder.minCabinPressureHpa >= FlightLogSynergyEngine.MIN_PLAUSIBLE_CABIN_PRESSURE_HPA) {
            add(String.format(Locale.US, "%.0f hPa", confounder.minCabinPressureHpa))
        }
        if (confounder.flightDurationMin > 0) {
            add(FormatUtils.formatDurationMin(confounder.flightDurationMin))
        }
    }
    return parts.ifEmpty { listOf(fallbackWindow) }.joinToString(" · ")
}

@Composable
fun FlightLogSynergyCard(
    summary: FlightSynergySummary,
    flightLogInstalled: Boolean,
    lastImportMs: Long,
    onImportJson: () -> Unit,
    onLoadDemo: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
    unitSystem: UnitSystem = UnitSystem.METRIC,
    onOpenFlightLog: (() -> Unit)? = null
) {
    val radColor = VitalColors.forCosmicRadiation(summary.radiation.tier)
    val confounder = summary.postFlightConfounder
    val jetLag = summary.circadianRecovery

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        border = BorderStroke(
            width = 1.dp,
            color = if (confounder.active) VitalColors.Amber.copy(alpha = 0.55f) else MaterialTheme.colorScheme.outline
        )
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header + FlightLog Installed badge
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Flight,
                        contentDescription = null,
                        tint = VitalColors.Sky,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text(
                            text = stringResource(R.string.flight_synergy_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (lastImportMs > 0L) {
                            Text(
                                text = stringResource(R.string.flight_synergy_last_import, FormatUtils.formatTimestampShort(lastImportMs)),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                Spacer(Modifier.width(6.dp))
                val badgeColor = if (flightLogInstalled) VitalColors.Emerald else VitalColors.Sky
                Surface(
                    shape = RoundedCornerShape(99.dp),
                    color = badgeColor.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.45f)),
                    onClick = { if (flightLogInstalled) onOpenFlightLog?.invoke() },
                    enabled = flightLogInstalled && onOpenFlightLog != null
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (flightLogInstalled) Icons.Filled.CheckCircle else Icons.Filled.AirplanemodeActive,
                            contentDescription = null,
                            tint = badgeColor,
                            modifier = Modifier.size(12.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = stringResource(
                                if (flightLogInstalled) R.string.flight_synergy_installed
                                else R.string.flight_synergy_not_installed
                            ),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = badgeColor,
                            maxLines = 1
                        )
                    }
                }
            }

            // Action Buttons: Import JSON, Demo Sample, Clear
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onImportJson,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Filled.UploadFile, null, Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        stringResource(R.string.flight_synergy_import_btn),
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(
                    onClick = onLoadDemo,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Filled.Science, null, Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        stringResource(R.string.flight_synergy_demo_btn),
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (summary.hasFlights) {
                    TextButton(
                        onClick = onClear,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Filled.DeleteSweep, null, tint = VitalColors.Coral, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(2.dp))
                        Text(
                            stringResource(R.string.flight_synergy_clear_btn),
                            fontSize = 11.sp,
                            color = VitalColors.Coral,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            if (!summary.hasFlights) {
                Text(
                    text = stringResource(R.string.flight_synergy_empty_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                // 1. Cumulative Cosmic Radiation Meter
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, radColor.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.flight_radiation_title),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = stringResource(summary.radiation.tier.labelRes()),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = radColor
                            )
                        }
                        Text(
                            text = stringResource(
                                R.string.flight_radiation_12m_value,
                                summary.radiation.rolling12mMicroSv,
                                summary.radiation.rolling12mMilliSv
                            ),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = radColor
                        )
                        LinearProgressIndicator(
                            progress = { (summary.radiation.publicAnnualLimitPct / 100.0).toFloat().coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(6.dp),
                            color = radColor,
                            trackColor = radColor.copy(alpha = 0.18f)
                        )
                        Text(
                            text = stringResource(
                                R.string.flight_radiation_icrp_ref,
                                summary.radiation.publicAnnualLimitPct,
                                summary.radiation.aircrewAnnualLimitPct
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = pluralStringResource(
                                R.plurals.flight_radiation_lifetime,
                                summary.radiation.lifetimeFlightCount,
                                summary.radiation.lifetimeMicroSv,
                                summary.radiation.lifetimeMilliSv,
                                summary.radiation.lifetimeFlightCount
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // 2. Active Jet-Lag / Circadian Phase-Shift Recovery Status
                CircadianJetLagPill(jetLag = jetLag)

                // 3. Active 48h Post-Flight Cabin Hypoxia Confounder Badge
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (confounder.active) VitalColors.Amber.copy(alpha = 0.13f) else MaterialTheme.colorScheme.surface,
                    border = BorderStroke(
                        1.dp,
                        if (confounder.active) VitalColors.Amber.copy(alpha = 0.55f) else MaterialTheme.colorScheme.outline
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (confounder.active) Icons.Filled.WarningAmber else Icons.Filled.FlightLand,
                            contentDescription = null,
                            tint = if (confounder.active) VitalColors.Amber else VitalColors.Emerald,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(
                                    if (confounder.active) R.string.flight_confounder_badge
                                    else R.string.flight_confounder_clear
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (confounder.active) VitalColors.Amber else VitalColors.Emerald
                            )
                            if (confounder.active) {
                                val (elapsedH, remainingH) = FlightLogSynergyEngine.complementaryConfounderHours(
                                    confounder.hoursSinceLanding
                                )
                                Text(
                                    text = stringResource(
                                        R.string.flight_confounder_detail,
                                        confounder.flightRoute,
                                        elapsedH,
                                        formatCabinStressDetail(confounder, unitSystem),
                                        remainingH
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }

                // Compact recent imported flights summary
                if (summary.recentFlights.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.flight_recent_flights_header),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        summary.recentFlights.take(3).forEach { f ->
                            val route = FlightLogSynergyEngine.formatRoute(f.originIata, f.destIata)
                            val ac = f.aircraftCode.ifBlank { "—" }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "$route ($ac) · ${FormatUtils.formatDateShort(f.endTimeMs)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = String.format(
                                        Locale.US,
                                        "%.1f µSv · %s",
                                        f.cosmicDoseMicroSv,
                                        formatSignedTzHours(f.timezoneDeltaHours)
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = VitalColors.Sky
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun CircadianJetLagPill(
    jetLag: CircadianRecoveryStatus,
    modifier: Modifier = Modifier,
    showGuidanceTip: Boolean = false
) {
    val accent = if (jetLag.active) VitalColors.Violet else VitalColors.Emerald
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = if (jetLag.active) accent.copy(alpha = 0.13f) else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (jetLag.active) accent.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outline
        )
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Filled.Public,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = stringResource(
                        if (jetLag.active) R.string.flight_jetlag_title else R.string.flight_jetlag_clear
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = accent
                )
            }
            if (jetLag.active) {
                Text(
                    text = stringResource(
                        R.string.flight_jetlag_active_detail,
                        jetLag.flightRoute,
                        formatSignedTzHours(jetLag.timezoneDeltaHours),
                        stringResource(jetLag.direction.labelRes()),
                        jetLag.remainingDays,
                        jetLag.estimatedPhaseLagHours
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                LinearProgressIndicator(
                    progress = { jetLag.progressPct.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(5.dp),
                    color = accent,
                    trackColor = accent.copy(alpha = 0.18f)
                )
                if (showGuidanceTip) {
                    val tipRes = if (jetLag.direction == CircadianShiftDirection.EASTWARD) {
                        R.string.flight_jetlag_east_tip
                    } else {
                        R.string.flight_jetlag_west_tip
                    }
                    Text(
                        text = stringResource(tipRes),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
fun CosmicRadiationLedgerCard(
    summary: FlightSynergySummary,
    modifier: Modifier = Modifier
) {
    val rad = summary.radiation
    val radColor = VitalColors.forCosmicRadiation(rad.tier)

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        border = BorderStroke(1.dp, radColor.copy(alpha = 0.45f))
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Flight, null, tint = radColor, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.flight_radiation_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
                Text(
                    text = stringResource(rad.tier.labelRes()),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = radColor
                )
            }

            if (!summary.hasFlights) {
                Text(
                    text = stringResource(R.string.vault_radiation_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Text(
                    text = stringResource(R.string.flight_radiation_12m_value, rad.rolling12mMicroSv, rad.rolling12mMilliSv),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = radColor
                )
                LinearProgressIndicator(
                    progress = { (rad.publicAnnualLimitPct / 100.0).toFloat().coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(6.dp),
                    color = radColor,
                    trackColor = radColor.copy(alpha = 0.18f)
                )
                Text(
                    text = stringResource(R.string.flight_radiation_icrp_ref, rad.publicAnnualLimitPct, rad.aircrewAnnualLimitPct),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = pluralStringResource(
                        R.plurals.flight_radiation_lifetime,
                        rad.lifetimeFlightCount,
                        rad.lifetimeMicroSv,
                        rad.lifetimeMilliSv,
                        rad.lifetimeFlightCount
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
