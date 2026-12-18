package com.vitallog.health.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.BluetoothSearching
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.BluetoothConnected
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.SelfImprovement
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitallog.health.R
import com.vitallog.health.VitalLogContainer
import com.vitallog.health.data.model.BleConnectionStatus
import com.vitallog.health.data.model.BodyPosture
import com.vitallog.health.data.model.BreathingPattern
import com.vitallog.health.data.model.DataSourceType
import com.vitallog.health.data.model.HrvProtocol
import com.vitallog.health.data.model.VitalType
import com.vitallog.health.data.prefs.VitalLogSettings
import com.vitallog.health.domain.DfaAlpha1Zone
import com.vitallog.health.domain.HrvAnalysisEngine
import com.vitallog.health.domain.HrvAnalysisResult
import com.vitallog.health.ui.components.PoincareScatterCanvas
import com.vitallog.health.ui.components.ResonanceBreathingPacer
import com.vitallog.health.ui.components.RrTachogramCanvas
import com.vitallog.health.ui.components.SpectralPowerBars
import com.vitallog.health.ui.labelRes
import com.vitallog.health.ui.orthostaticStatusLabelRes
import com.vitallog.health.ui.theme.VitalColors
import com.vitallog.health.util.FormatUtils
import com.vitallog.health.widget.VitalLogGlanceWidget
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
fun HrvBleLabScreen(
    container: VitalLogContainer,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val bleManager = container.bleMedicalManager
    val bleState by bleManager.state.collectAsStateWithLifecycle()
    val settings by container.settingsRepository.settingsFlow.collectAsStateWithLifecycle(VitalLogSettings())
    val savedSessions by container.repository.hrvSessionsFlow.collectAsStateWithLifecycle(emptyList())

    var hasBlePerm by remember { mutableStateOf(bleManager.hasBlePermissions()) }
    var unfilteredScan by remember { mutableStateOf(false) }
    var selectedPosture by remember { mutableStateOf(BodyPosture.SUPINE) }
    var selectedProtocol by remember { mutableStateOf(HrvProtocol.MORNING_READINESS) }
    var breathingActive by remember { mutableStateOf(false) }
    var breathingSec by remember { mutableFloatStateOf(0f) }
    var orthoSupine by remember { mutableStateOf<HrvAnalysisResult?>(null) }
    var orthoStanding by remember { mutableStateOf<HrvAnalysisResult?>(null) }

    val blePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        hasBlePerm = bleManager.hasBlePermissions()
        if (hasBlePerm) bleManager.startScan(unfiltered = unfilteredScan)
    }

    LaunchedEffect(breathingActive) {
        if (!breathingActive) {
            breathingSec = 0f
            return@LaunchedEffect
        }
        while (breathingActive) {
            delay(100L)
            breathingSec += 0.1f
        }
    }

    val liveAnalysis = remember(bleState.liveRrBufferMs) {
        if (bleState.liveRrBufferMs.size >= 8) {
            HrvAnalysisEngine.analyze(bleState.liveRrBufferMs)
        } else null
    }

    val liveCoherence = remember(bleState.liveRrBufferMs, settings.breathingPattern) {
        if (bleState.liveRrBufferMs.size >= 20) {
            HrvAnalysisEngine.computeBreathingCoherence(
                bleState.liveRrBufferMs,
                settings.breathingPattern.targetBreathsPerMin
            )
        } else 0
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Column {
                    Text(
                        text = stringResource(R.string.ble_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = VitalColors.TealBright
                    )
                    Text(
                        text = stringResource(R.string.ble_profiles_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // BLE Connection & Simulator Card
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = when (bleState.status) {
                                        BleConnectionStatus.CONNECTED, BleConnectionStatus.SIMULATING -> Icons.Filled.BluetoothConnected
                                        BleConnectionStatus.SCANNING, BleConnectionStatus.CONNECTING -> Icons.AutoMirrored.Filled.BluetoothSearching
                                        BleConnectionStatus.DISCONNECTED -> Icons.Filled.Bluetooth
                                    },
                                    contentDescription = null,
                                    tint = if (bleState.status == BleConnectionStatus.CONNECTED || bleState.status == BleConnectionStatus.SIMULATING) {
                                        VitalColors.TealBright
                                    } else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.width(8.dp))
                                Column {
                                    Text(
                                        text = bleState.connectedDeviceName ?: bleState.status.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    val sub = buildList {
                                        bleState.bodySensorLocation?.let { add(it) }
                                        bleState.batteryLevelPct?.let { add("Bat $it%") }
                                        if (bleState.statusMessage.isNotBlank()) add(bleState.statusMessage)
                                    }.joinToString(" · ")
                                    if (sub.isNotBlank()) {
                                        Text(sub, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (!hasBlePerm) {
                                Button(
                                    onClick = {
                                        val perms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
                                        } else {
                                            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
                                        }
                                        blePermissionLauncher.launch(perms)
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(stringResource(R.string.ble_grant_perm), fontSize = 12.sp)
                                }
                            } else if (bleState.status == BleConnectionStatus.SCANNING) {
                                OutlinedButton(onClick = { bleManager.stopScan() }, modifier = Modifier.weight(1f)) {
                                    Text(stringResource(R.string.ble_stop_scan), fontSize = 12.sp)
                                }
                            } else if (bleState.status == BleConnectionStatus.CONNECTED) {
                                OutlinedButton(onClick = { bleManager.disconnect() }, modifier = Modifier.weight(1f)) {
                                    Text(stringResource(R.string.ble_disconnect), fontSize = 12.sp)
                                }
                            } else {
                                Button(onClick = { bleManager.startScan(unfiltered = unfilteredScan) }, modifier = Modifier.weight(1f)) {
                                    Text(stringResource(R.string.ble_scan), fontSize = 12.sp)
                                }
                            }

                            if (bleState.status == BleConnectionStatus.SIMULATING) {
                                OutlinedButton(onClick = { bleManager.stopSimulator() }, modifier = Modifier.weight(1f)) {
                                    Icon(Icons.Filled.Stop, null, Modifier.size(15.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(stringResource(R.string.ble_stop_demo), fontSize = 12.sp)
                                }
                            } else {
                                OutlinedButton(
                                    onClick = {
                                        val respHz = (settings.breathingPattern.targetBreathsPerMin / 60.0).coerceIn(0.08, 0.30)
                                        bleManager.startDemoSimulator(targetRespirationHz = respHz)
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Filled.PlayArrow, null, Modifier.size(15.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(stringResource(R.string.ble_demo_mode), fontSize = 12.sp)
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilterChip(
                                selected = unfilteredScan,
                                onClick = { unfilteredScan = !unfilteredScan },
                                label = { Text(stringResource(R.string.ble_scan_all_devices), fontSize = 11.sp) }
                            )
                        }

                        // Discovered BLE sensors list
                        if (bleState.discoveredDevices.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                for (dev in bleState.discoveredDevices.take(6)) {
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = MaterialTheme.colorScheme.surface,
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(10.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(dev.name, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                                Text(
                                                    "${dev.address} · ${dev.rssi} dBm · ${dev.advertisedProfiles.joinToString { "0x${it.shortUuidHex}" }}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            OutlinedButton(
                                                onClick = { bleManager.connectToDevice(dev.address) },
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                            ) {
                                                Text(stringResource(R.string.ble_connect), fontSize = 11.sp)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Live BLE Medical Peripheral Snapshots (SpO2 / BP / Scale / Temp)
            if (bleState.latestPulseOximeter != null || bleState.latestBloodPressure != null ||
                bleState.latestWeight != null || bleState.latestTemperature != null
            ) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                stringResource(R.string.ble_live_profiles_title),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            val srcType = if (bleState.status == BleConnectionStatus.SIMULATING) DataSourceType.SIMULATOR else DataSourceType.BLE_SENSOR
                            val devName = bleState.connectedDeviceName.orEmpty()

                            bleState.latestPulseOximeter?.let { plx ->
                                LiveBleVitalRow(
                                    label = "0x1822 SpO₂",
                                    value = String.format(Locale.US, "%.0f%% · PR %.0f bpm", plx.spo2Pct, plx.pulseRateBpm)
                                ) {
                                    scope.launch {
                                        container.repository.saveVital(
                                            type = VitalType.SPO2,
                                            primaryValue = plx.spo2Pct,
                                            tertiaryValue = plx.pulseRateBpm,
                                            unit = "%",
                                            source = srcType,
                                            deviceName = devName
                                        )
                                        runCatching { VitalLogGlanceWidget.refreshAll(context) }
                                        snackbarHostState.showSnackbar(
                                            context.getString(R.string.ble_saved_reading, "SpO₂ ${plx.spo2Pct.toInt()}%")
                                        )
                                    }
                                }
                            }
                            bleState.latestBloodPressure?.let { bp ->
                                LiveBleVitalRow(
                                    label = "0x1810 ${stringResource(R.string.vitals_tab_bp)}",
                                    value = String.format(Locale.US, "%.0f/%.0f mmHg (MAP %.0f)", bp.systolicMmHg, bp.diastolicMmHg, bp.meanArterialPressureMmHg)
                                ) {
                                    scope.launch {
                                        container.repository.saveVital(
                                            type = VitalType.BLOOD_PRESSURE,
                                            primaryValue = bp.systolicMmHg,
                                            secondaryValue = bp.diastolicMmHg,
                                            tertiaryValue = bp.pulseRateBpm,
                                            unit = "mmHg",
                                            source = srcType,
                                            deviceName = devName,
                                            flagIrregular = bp.irregularPulseDetected
                                        )
                                        runCatching { VitalLogGlanceWidget.refreshAll(context) }
                                        snackbarHostState.showSnackbar(
                                            context.getString(R.string.ble_saved_reading, "${bp.systolicMmHg.toInt()}/${bp.diastolicMmHg.toInt()} mmHg")
                                        )
                                    }
                                }
                            }
                            bleState.latestWeight?.let { wt ->
                                LiveBleVitalRow(
                                    label = "0x181D ${stringResource(R.string.vitals_tab_body)}",
                                    value = FormatUtils.formatWeight(wt.weightKg, settings.unitSystem)
                                ) {
                                    scope.launch {
                                        container.repository.saveVital(
                                            type = VitalType.WEIGHT,
                                            primaryValue = wt.weightKg,
                                            secondaryValue = wt.bmi,
                                            unit = "kg",
                                            source = srcType,
                                            deviceName = devName
                                        )
                                        runCatching { VitalLogGlanceWidget.refreshAll(context) }
                                        snackbarHostState.showSnackbar(
                                            context.getString(R.string.ble_saved_reading, FormatUtils.formatWeight(wt.weightKg, settings.unitSystem))
                                        )
                                    }
                                }
                            }
                            bleState.latestTemperature?.let { tmp ->
                                LiveBleVitalRow(
                                    label = "0x1809 ${stringResource(R.string.vitals_tab_oxygen)}",
                                    value = FormatUtils.formatTemperature(tmp.temperatureC, settings.unitSystem)
                                ) {
                                    scope.launch {
                                        container.repository.saveVital(
                                            type = VitalType.BODY_TEMP,
                                            primaryValue = tmp.temperatureC,
                                            unit = "°C",
                                            source = srcType,
                                            deviceName = devName,
                                            contextTag = tmp.temperatureType
                                        )
                                        runCatching { VitalLogGlanceWidget.refreshAll(context) }
                                        snackbarHostState.showSnackbar(
                                            context.getString(R.string.ble_saved_reading, FormatUtils.formatTemperature(tmp.temperatureC, settings.unitSystem))
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Live HRV Capture Cockpit
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    border = BorderStroke(1.dp, VitalColors.Teal.copy(alpha = 0.4f))
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.Favorite, null, tint = VitalColors.TealBright, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = bleState.latestHeartRate?.let { "${it.heartRateBpm} bpm" } ?: "-- bpm",
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = VitalColors.TealBright
                                )
                            }
                            Text(
                                text = "${bleState.liveRrBufferMs.size} R-R beats",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        // Posture & Protocol selectors
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            BodyPosture.entries.forEach { p ->
                                FilterChip(
                                    selected = selectedPosture == p,
                                    onClick = { selectedPosture = p },
                                    label = { Text(p.name, fontSize = 11.sp) }
                                )
                            }
                            HrvProtocol.entries.forEach { proto ->
                                FilterChip(
                                    selected = selectedProtocol == proto,
                                    onClick = { selectedProtocol = proto },
                                    label = { Text(proto.name.replace('_', ' '), fontSize = 11.sp) }
                                )
                            }
                        }

                        Text(
                            stringResource(R.string.hrv_tachogram_title),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        RrTachogramCanvas(
                            rrIntervalsMs = liveAnalysis?.cleanedRrMs ?: bleState.liveRrBufferMs,
                            artifactIndices = liveAnalysis?.artifactIndices ?: emptySet()
                        )

                        if (liveAnalysis != null) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                StatMini("rMSSD", String.format(Locale.US, "%.1f ms", liveAnalysis.rmssdMs), Modifier.weight(1f))
                                StatMini("SDNN", String.format(Locale.US, "%.1f ms", liveAnalysis.sdnnMs), Modifier.weight(1f))
                                StatMini("pNN50", String.format(Locale.US, "%.0f%%", liveAnalysis.pnn50Pct), Modifier.weight(1f))
                                StatMini("DFA-α1", String.format(Locale.US, "%.2f", liveAnalysis.dfaAlpha1), Modifier.weight(1f))
                                StatMini("SI", String.format(Locale.US, "%.0f", liveAnalysis.baevskyStressIndex), Modifier.weight(1f))
                            }

                            val dfaZone = HrvAnalysisEngine.classifyDfaAlpha1Zone(liveAnalysis.dfaAlpha1)
                            val dfaColor = when (dfaZone) {
                                DfaAlpha1Zone.AEROBIC_BASE_Z1_Z2 -> VitalColors.Emerald
                                DfaAlpha1Zone.AEROBIC_THRESHOLD_VT1 -> VitalColors.Amber
                                DfaAlpha1Zone.ANAEROBIC_OR_FATIGUE -> VitalColors.Coral
                            }
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = dfaColor.copy(alpha = 0.14f),
                                border = BorderStroke(1.dp, dfaColor.copy(alpha = 0.45f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = stringResource(dfaZone.labelRes()),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = dfaColor
                                    )
                                    Text(
                                        text = String.format(Locale.US, "EDR %.1f br/m", liveAnalysis.spectral.edrBreathsPerMin),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = VitalColors.Cyan
                                    )
                                }
                            }

                            Text(
                                stringResource(R.string.hrv_poincare_title),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            PoincareScatterCanvas(
                                rrIntervalsMs = liveAnalysis.cleanedRrMs,
                                sd1Ms = liveAnalysis.sd1Ms,
                                sd2Ms = liveAnalysis.sd2Ms
                            )
                            Text(
                                String.format(
                                    Locale.US,
                                    "SD1 %.1f ms · SD2 %.1f ms · SD1/SD2 %.2f · Artifacts %.1f%% (%s)",
                                    liveAnalysis.sd1Ms,
                                    liveAnalysis.sd2Ms,
                                    liveAnalysis.sd1Sd2Ratio,
                                    liveAnalysis.artifactPct,
                                    liveAnalysis.qualityGrade.name
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            Text(
                                stringResource(R.string.hrv_spectral_title),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            SpectralPowerBars(spectral = liveAnalysis.spectral)
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    val analysis = liveAnalysis ?: return@Button
                                    val src = if (bleState.status == BleConnectionStatus.SIMULATING) {
                                        DataSourceType.SIMULATOR
                                    } else DataSourceType.BLE_SENSOR
                                    scope.launch {
                                        container.repository.saveHrvAnalysis(
                                            result = analysis,
                                            protocol = selectedProtocol,
                                            posture = selectedPosture,
                                            source = src,
                                            deviceName = bleState.connectedDeviceName.orEmpty()
                                        )
                                        runCatching { VitalLogGlanceWidget.refreshAll(context) }
                                        snackbarHostState.showSnackbar(
                                            context.getString(
                                                R.string.ble_saved_reading,
                                                String.format(Locale.US, "HRV rMSSD %.1f ms", analysis.rmssdMs)
                                            )
                                        )
                                    }
                                },
                                enabled = liveAnalysis != null,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Filled.Save, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.hrv_finish_save), fontSize = 12.sp)
                            }
                            OutlinedButton(
                                onClick = { bleManager.clearRrBuffer() },
                                enabled = bleState.liveRrBufferMs.isNotEmpty()
                            ) {
                                Text(stringResource(R.string.hrv_discard), fontSize = 12.sp)
                            }
                        }
                    }
                }
            }

            // Resonance Breathing Pacer (RSA Coherence)
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.SelfImprovement, null, tint = VitalColors.TealBright)
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    stringResource(R.string.hrv_breathing_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            BreathingPattern.entries.forEach { pat ->
                                FilterChip(
                                    selected = settings.breathingPattern == pat,
                                    onClick = { scope.launch { container.settingsRepository.setBreathingPattern(pat) } },
                                    label = { Text(pat.name.replace('_', ' '), fontSize = 11.sp) }
                                )
                            }
                        }
                        if (breathingActive) {
                            ResonanceBreathingPacer(
                                pattern = settings.breathingPattern,
                                cycleProgressSec = breathingSec,
                                coherenceScore = liveCoherence
                            )
                        }
                        OutlinedButton(
                            onClick = { breathingActive = !breathingActive },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                if (breathingActive) stringResource(R.string.hrv_stop_breathing)
                                else stringResource(R.string.hrv_start_breathing)
                            )
                        }
                    }
                }
            }

            // Guided Orthostatic Autonomic Stress Test (Supine -> Standing)
            item {
                val orthoResult = remember(orthoSupine, orthoStanding) {
                    val sup = orthoSupine
                    val std = orthoStanding
                    if (sup != null && std != null) HrvAnalysisEngine.evaluateOrthostaticTest(sup, std) else null
                }
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.hrv_ortho_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = stringResource(R.string.hrv_ortho_subtitle),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    liveAnalysis?.let {
                                        orthoSupine = it
                                        orthoStanding = null
                                        bleManager.clearRrBuffer()
                                    }
                                },
                                enabled = liveAnalysis != null,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(stringResource(R.string.hrv_ortho_capture_supine), fontSize = 11.sp)
                            }
                            Button(
                                onClick = { liveAnalysis?.let { orthoStanding = it } },
                                enabled = orthoSupine != null && liveAnalysis != null,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(stringResource(R.string.hrv_ortho_capture_standing), fontSize = 11.sp)
                            }
                        }
                        if (orthoSupine != null && orthoResult == null) {
                            Text(
                                text = stringResource(
                                    R.string.hrv_ortho_supine_locked,
                                    orthoSupine!!.meanHrBpm,
                                    orthoSupine!!.rmssdMs
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = VitalColors.TealBright
                            )
                        }
                        if (orthoResult != null) {
                            val orthoStatusText = stringResource(orthostaticStatusLabelRes(orthoResult.statusLabel))
                            val orthoColor = when (orthoResult.statusLabel) {
                                "SYMPATHETIC_OVERREACH" -> VitalColors.Coral
                                "MODERATE_FATIGUE" -> VitalColors.Amber
                                "PARASYMPATHETIC_SATURATION" -> VitalColors.Cyan
                                else -> VitalColors.Emerald
                            }
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = orthoColor.copy(alpha = 0.14f),
                                border = BorderStroke(1.dp, orthoColor.copy(alpha = 0.45f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = orthoStatusText,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = orthoColor
                                    )
                                    Text(
                                        text = String.format(
                                            Locale.US,
                                            "HR %.0f → %.0f bpm (Δ%+.0f) · rMSSD %.0f → %.0f ms (Δln %+.2f)",
                                            orthoResult.supineHrBpm,
                                            orthoResult.standingHrBpm,
                                            orthoResult.deltaHrBpm,
                                            orthoResult.supineRmssdMs,
                                            orthoResult.standingRmssdMs,
                                            orthoResult.deltaLnRmssd
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        val standing = orthoStanding ?: return@Button
                                        val src = if (bleState.status == BleConnectionStatus.SIMULATING) {
                                            DataSourceType.SIMULATOR
                                        } else DataSourceType.BLE_SENSOR
                                        val note = String.format(
                                            Locale.US,
                                            "Orthostatic: HR %.0f->%.0f (%+.0f), rMSSD %.0f->%.0f (Δln %+.2f), %s",
                                            orthoResult.supineHrBpm,
                                            orthoResult.standingHrBpm,
                                            orthoResult.deltaHrBpm,
                                            orthoResult.supineRmssdMs,
                                            orthoResult.standingRmssdMs,
                                            orthoResult.deltaLnRmssd,
                                            orthoResult.statusLabel
                                        )
                                        scope.launch {
                                            container.repository.saveHrvAnalysis(
                                                result = standing,
                                                protocol = HrvProtocol.ORTHOSTATIC,
                                                posture = BodyPosture.STANDING,
                                                source = src,
                                                deviceName = bleState.connectedDeviceName.orEmpty(),
                                                notes = note
                                            )
                                            runCatching { VitalLogGlanceWidget.refreshAll(context) }
                                            snackbarHostState.showSnackbar(
                                                context.getString(R.string.hrv_ortho_saved, orthoStatusText)
                                            )
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(stringResource(R.string.hrv_ortho_save), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                OutlinedButton(
                                    onClick = {
                                        orthoSupine = null
                                        orthoStanding = null
                                    }
                                ) {
                                    Text(stringResource(R.string.hrv_ortho_reset), fontSize = 11.sp)
                                }
                            }
                        }
                    }
                }
            }

            // Recorded HRV Sessions History
            item {
                Text(
                    text = "${stringResource(R.string.hrv_sessions_title)} (${savedSessions.size})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
            }
            items(savedSessions.take(20), key = { it.id }) { session ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            val hrLabel = if (session.meanHrBpm > 0f) {
                                String.format(Locale.US, "HR %.0f bpm", session.meanHrBpm)
                            } else {
                                "HR --"
                            }
                            Text(
                                text = String.format(
                                    Locale.US,
                                    "rMSSD %.1f ms · %s · DFA-α1 %.2f",
                                    session.rmssdMs,
                                    hrLabel,
                                    session.dfaAlpha1
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = VitalColors.TealBright
                            )
                            Text(
                                text = String.format(
                                    Locale.US,
                                    "%s · SDNN %.0f · LF/HF %.2f · SI %.0f · %s",
                                    FormatUtils.formatTimestampShort(session.timestampMs),
                                    session.sdnnMs,
                                    session.lfHfRatio,
                                    session.baevskyStressIndex,
                                    session.source.name
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = {
                            scope.launch {
                                container.repository.deleteHrvSession(session.id)
                                runCatching { VitalLogGlanceWidget.refreshAll(context) }
                            }
                        }) {
                            Icon(Icons.Filled.DeleteOutline, contentDescription = stringResource(R.string.action_delete))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveBleVitalRow(label: String, value: String, onSave: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = VitalColors.TealBright)
        }
        OutlinedButton(onClick = onSave, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
            Text(stringResource(R.string.ble_save_reading), fontSize = 11.sp)
        }
    }
}

@Composable
private fun StatMini(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            value,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
