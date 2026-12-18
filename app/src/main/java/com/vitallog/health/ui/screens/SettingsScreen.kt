package com.vitallog.health.ui.screens

import android.content.Intent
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitallog.health.BuildConfig
import com.vitallog.health.R
import com.vitallog.health.VitalLogContainer
import com.vitallog.health.data.healthconnect.HealthConnectAvailability
import com.vitallog.health.data.healthconnect.HealthConnectManager
import com.vitallog.health.data.model.AppThemeMode
import com.vitallog.health.data.model.BiologicalSex
import com.vitallog.health.data.model.UnitSystem
import com.vitallog.health.data.prefs.VitalLogSettings
import com.vitallog.health.domain.AppSecurityLockEngine
import com.vitallog.health.domain.ClinicalExportEngine
import com.vitallog.health.domain.FlightLogParseOutcome
import com.vitallog.health.domain.FlightLogSynergyEngine
import com.vitallog.health.domain.MedicalVaultCryptoEngine
import com.vitallog.health.domain.PassphraseStrength
import com.vitallog.health.domain.VaultDecryptOutcome
import com.vitallog.health.domain.VektorLogSynergyEngine
import com.vitallog.health.ui.components.FlightLogSynergyCard
import com.vitallog.health.ui.components.rememberResumeTick
import com.vitallog.health.ui.labelRes
import com.vitallog.health.ui.securityAuditCheckLabelRes
import com.vitallog.health.ui.theme.VitalColors
import com.vitallog.health.util.AppLanguage
import com.vitallog.health.util.AppLocaleManager
import com.vitallog.health.util.FormatUtils
import com.vitallog.health.widget.VitalLogGlanceWidget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

@Composable
fun SettingsScreen(
    container: VitalLogContainer,
    onRequestImmediateLock: () -> Unit,
    onShowHealthRationale: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val settings by container.settingsRepository.settingsFlow.collectAsStateWithLifecycle(VitalLogSettings())
    val vaultItemsAsc by container.repository.vaultItemsAscFlow.collectAsStateWithLifecycle(emptyList())
    val flightExposures by container.repository.flightExposuresFlow.collectAsStateWithLifecycle(emptyList())
    val resumeTick = rememberResumeTick()
    val flightSynergy = remember(flightExposures, resumeTick) { FlightLogSynergyEngine.evaluate(flightExposures) }
    val flightLogInstalled = remember(resumeTick) { container.isFlightLogInstalled() }

    val zeroInternetVerified = remember { container.verifyZeroInternetPermission() }
    val chainValid = remember(vaultItemsAsc) { MedicalVaultCryptoEngine.verifyRecordChain(vaultItemsAsc).valid }
    val securityAudit = remember(zeroInternetVerified, settings, chainValid) {
        ClinicalExportEngine.evaluateSecurityAudit(zeroInternetVerified, settings, chainValid)
    }

    val hcAvailability = remember { container.healthConnectManager.checkAvailability() }
    var hcGrantedCount by remember { mutableIntStateOf(0) }
    var currentLanguage by remember { mutableStateOf(AppLocaleManager.getCurrentLanguage(context)) }

    LaunchedEffect(hcAvailability) {
        if (hcAvailability == HealthConnectAvailability.AVAILABLE) {
            hcGrantedCount = container.healthConnectManager.getGrantedPermissions()
                .intersect(HealthConnectManager.REQUIRED_PERMISSIONS).size
        }
    }

    val hcPermissionLauncher = rememberLauncherForActivityResult(
        contract = PermissionController.createRequestPermissionResultContract()
    ) { granted ->
        hcGrantedCount = granted.intersect(HealthConnectManager.REQUIRED_PERMISSIONS).size
        scope.launch {
            val outcome = container.repository.syncHealthConnect()
            runCatching { VitalLogGlanceWidget.refreshAll(context) }
            snackbarHostState.showSnackbar(
                "Health Connect synced: +${outcome.importedHrvCount} HRV, +${outcome.importedVitalsCount} vitals, +${outcome.importedSleepCount} sleep"
            )
        }
    }

    // Encrypted Vault Export / Restore & VektorLog Import dialogs
    var showEncryptExportDialog by remember { mutableStateOf(false) }
    var pendingRestoreVaultText by remember { mutableStateOf<String?>(null) }
    var pendingVektorEncryptedText by remember { mutableStateOf<String?>(null) }
    var showPinDialog by remember { mutableStateOf(false) }
    var showProfileDialog by remember { mutableStateOf(false) }

    val vektorLogFilePicker = rememberLauncherForActivityResult(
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
            if (raw.isNullOrBlank()) {
                snackbarHostState.showSnackbar("Could not read file (or exceeds 32 MB limit)")
                return@launch
            }
            if (VektorLogSynergyEngine.isVektorLogEncryptedVault(raw)) {
                pendingVektorEncryptedText = raw
            } else {
                val res = withContext(Dispatchers.Default) { container.repository.importVektorLogContent(raw) }
                if (res != null) {
                    runCatching { VitalLogGlanceWidget.refreshAll(context) }
                    snackbarHostState.showSnackbar(
                        String.format(
                            Locale.US,
                            "VektorLog imported: %d workouts · CTL %.1f / ATL %.1f / ACWR %.2f",
                            res.importedWorkouts, res.latestCtl, res.latestAtl, res.latestAcwr
                        )
                    )
                } else {
                    snackbarHostState.showSnackbar("Unrecognized VektorLog backup format")
                }
            }
        }
    }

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

    val vitalVaultFilePicker = rememberLauncherForActivityResult(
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
            if (raw.isNullOrBlank() || !MedicalVaultCryptoEngine.isEncryptedVitalVault(raw)) {
                snackbarHostState.showSnackbar("Not a valid .vitalvault.json archive (or >32 MB)")
            } else {
                pendingRestoreVaultText = raw
            }
        }
    }

    val loghubMissingMsg = stringResource(R.string.settings_loghub_missing)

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
                Text(
                    text = stringResource(R.string.settings_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = VitalColors.TealBright
                )
            }

            // 1. Android Health Connect (Local On-Device)
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    border = BorderStroke(1.dp, VitalColors.Teal.copy(alpha = 0.45f))
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.HealthAndSafety, null, tint = VitalColors.TealBright)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.hc_section_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        }
                        val statusText = when (hcAvailability) {
                            HealthConnectAvailability.AVAILABLE ->
                                "${stringResource(R.string.hc_status_available)} · $hcGrantedCount/${HealthConnectManager.REQUIRED_PERMISSIONS.size} perms"
                            HealthConnectAvailability.PROVIDER_UPDATE_REQUIRED -> stringResource(R.string.hc_status_update)
                            HealthConnectAvailability.UNAVAILABLE -> stringResource(R.string.hc_status_unavailable)
                        }
                        Text(statusText, style = MaterialTheme.typography.bodySmall, color = VitalColors.TealBright)
                        if (settings.lastHealthConnectSyncMs > 0L) {
                            Text(
                                "Last sync: ${FormatUtils.formatTimestampShort(settings.lastHealthConnectSyncMs)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    if (hcAvailability == HealthConnectAvailability.AVAILABLE) {
                                        hcPermissionLauncher.launch(HealthConnectManager.REQUIRED_PERMISSIONS)
                                    } else {
                                        scope.launch { snackbarHostState.showSnackbar(statusText) }
                                    }
                                },
                                enabled = hcAvailability == HealthConnectAvailability.AVAILABLE,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(stringResource(R.string.hc_grant_permissions), fontSize = 11.sp)
                            }
                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        val res = container.repository.syncHealthConnect()
                                        runCatching { VitalLogGlanceWidget.refreshAll(context) }
                                        snackbarHostState.showSnackbar(
                                            res.errorMessage ?: "Synced +${res.importedHrvCount} HRV, +${res.importedVitalsCount} vitals, +${res.importedSleepCount} sleep"
                                        )
                                    }
                                },
                                enabled = hcAvailability == HealthConnectAvailability.AVAILABLE
                            ) {
                                Icon(Icons.Filled.Sync, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.action_sync_now), fontSize = 11.sp)
                            }
                        }
                        TextButton(onClick = onShowHealthRationale) {
                            Text(stringResource(R.string.hc_rationale_button), fontSize = 12.sp)
                        }
                    }
                }
            }

            // 2. VektorLog Direct Synergy
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Explore, null, tint = VitalColors.Emerald)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.synergy_section_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        }
                        if (settings.lastVektorLogImportMs > 0L) {
                            Text(
                                "Last VektorLog import: ${FormatUtils.formatTimestampShort(settings.lastVektorLogImportMs)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Button(
                            onClick = { vektorLogFilePicker.launch(arrayOf("application/json", "text/*", "*/*")) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(stringResource(R.string.synergy_import_btn), fontSize = 12.sp)
                        }
                    }
                }
            }

            // 2b. FlightLog Direct Offline Synergy
            item {
                FlightLogSynergyCard(
                    summary = flightSynergy,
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

            // 3. AES-256-GCM Encrypted Medical Vault Backup
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Lock, null, tint = VitalColors.TealBright)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.vault_backup_section), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { showEncryptExportDialog = true }, modifier = Modifier.weight(1f)) {
                                Text(stringResource(R.string.vault_export_encrypted), fontSize = 11.sp)
                            }
                            OutlinedButton(
                                onClick = { vitalVaultFilePicker.launch(arrayOf("application/json", "*/*")) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(stringResource(R.string.vault_import_encrypted), fontSize = 11.sp)
                            }
                        }
                    }
                }
            }

            // 4. Security, PIN Lock & 7-Check Audit
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Security, null, tint = VitalColors.TealBright)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "${stringResource(R.string.security_section_title)} (${securityAudit.score0to100}/100)",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(stringResource(R.string.security_flag_secure), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                            Switch(
                                checked = settings.flagSecureEnabled,
                                onCheckedChange = { scope.launch { container.settingsRepository.setFlagSecure(it) } }
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(stringResource(R.string.security_pin_lock), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                            Switch(
                                checked = settings.appLockEnabled,
                                onCheckedChange = { wantEnable ->
                                    if (wantEnable && settings.appLockPinHash.isBlank()) {
                                        showPinDialog = true
                                    } else {
                                        scope.launch { container.settingsRepository.setAppLock(wantEnable) }
                                    }
                                }
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { showPinDialog = true }, modifier = Modifier.weight(1f)) {
                                Text(stringResource(R.string.security_set_pin), fontSize = 12.sp)
                            }
                            if (settings.appLockEnabled && settings.appLockPinHash.isNotBlank()) {
                                Button(onClick = onRequestImmediateLock, modifier = Modifier.weight(1f)) {
                                    Text(stringResource(R.string.security_lock_now), fontSize = 12.sp)
                                }
                            }
                        }
                        if (settings.appLockEnabled && settings.appLockPinHash.isNotBlank()) {
                            Text(
                                stringResource(R.string.security_lock_timeout),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf(0 to "0s", 30 to "30s", 60 to "60s", 300 to "5m").forEach { (sec, label) ->
                                    FilterChip(
                                        selected = settings.appLockTimeoutSec == sec,
                                        onClick = { scope.launch { container.settingsRepository.setAppLockTimeout(sec) } },
                                        label = { Text(label, fontSize = 11.sp) }
                                    )
                                }
                            }
                        }

                        // 7-Check Privacy Audit Breakdown
                        Text(stringResource(R.string.security_audit_title), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            for (chk in securityAudit.checks) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = if (chk.passed) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
                                        contentDescription = null,
                                        tint = if (chk.passed) VitalColors.Emerald else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = "${stringResource(securityAuditCheckLabelRes(chk.id))} (+${chk.weight})",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (chk.passed) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 5. Physiology Profile, Theme, Units, Language, LogHub Updates
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(stringResource(R.string.profile_section_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        OutlinedButton(onClick = { showProfileDialog = true }, modifier = Modifier.fillMaxWidth()) {
                            Text(
                                stringResource(
                                    R.string.profile_summary_line,
                                    settings.userAge,
                                    settings.userHeightCm.toInt(),
                                    stringResource(settings.biologicalSex.labelRes()),
                                    settings.targetSleepHours
                                )
                            )
                        }

                        Text(stringResource(R.string.settings_theme), style = MaterialTheme.typography.labelMedium)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            AppThemeMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = settings.themeMode == mode,
                                    onClick = { scope.launch { container.settingsRepository.setThemeMode(mode) } },
                                    label = { Text(mode.name.replace('_', ' '), fontSize = 11.sp) }
                                )
                            }
                        }

                        Text(stringResource(R.string.settings_units), style = MaterialTheme.typography.labelMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            UnitSystem.entries.forEach { u ->
                                FilterChip(
                                    selected = settings.unitSystem == u,
                                    onClick = { scope.launch { container.settingsRepository.setUnitSystem(u) } },
                                    label = { Text(u.name, fontSize = 11.sp) }
                                )
                            }
                        }

                        Text(stringResource(R.string.settings_language), style = MaterialTheme.typography.labelMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AppLanguage.entries.forEach { lang ->
                                FilterChip(
                                    selected = currentLanguage == lang,
                                    onClick = {
                                        currentLanguage = lang
                                        AppLocaleManager.setLanguage(context, lang)
                                    },
                                    label = { Text(lang.name, fontSize = 11.sp) }
                                )
                            }
                        }

                        // LogHub Zero-Internet Suite Auto-Updater Bridge
                        OutlinedButton(
                            onClick = {
                                val hubIntent = Intent("com.loghub.suite.ACTION_CHECK_UPDATES").apply {
                                    putExtra("extra_package_id", context.packageName)
                                    putExtra("extra_auto_check", true)
                                }
                                val launched = runCatching {
                                    if (hubIntent.resolveActivity(context.packageManager) != null) {
                                        context.startActivity(hubIntent)
                                        true
                                    } else false
                                }.getOrDefault(false)
                                if (!launched) {
                                    scope.launch { snackbarHostState.showSnackbar(loghubMissingMsg) }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Filled.SystemUpdate, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.settings_updates_loghub), fontSize = 12.sp)
                        }

                        Text(
                            text = "VitalLog v${BuildConfig.VERSION_NAME} (${BuildConfig.APPLICATION_ID}) · 0 INTERNET",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    // Export Encrypted .vitalvault.json Dialog
    if (showEncryptExportDialog) {
        var pass by remember { mutableStateOf("") }
        val strength = MedicalVaultCryptoEngine.evaluatePassphraseStrength(pass)
        AlertDialog(
            onDismissRequest = { showEncryptExportDialog = false },
            title = { Text(stringResource(R.string.vault_export_encrypted)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("AES-256-GCM + PBKDF2-SHA256 (120,000 iterations) + GZIP", style = MaterialTheme.typography.labelSmall)
                    OutlinedTextField(
                        value = pass,
                        onValueChange = { pass = it },
                        label = { Text("Vault Passphrase (8+ chars)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true
                    )
                    Text(
                        text = "Strength: ${strength.name}",
                        color = when (strength) {
                            PassphraseStrength.STRONG -> VitalColors.Emerald
                            PassphraseStrength.FAIR -> VitalColors.Amber
                            PassphraseStrength.WEAK -> VitalColors.Coral
                        },
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = pass.length >= 6,
                    onClick = {
                        val chars = pass.toCharArray()
                        showEncryptExportDialog = false
                        scope.launch {
                            val doc = withContext(Dispatchers.Default) {
                                try {
                                    container.repository.buildEncryptedVaultBackup(chars)
                                } finally {
                                    chars.fill('\u0000')
                                }
                            }
                            val uri = withContext(Dispatchers.IO) {
                                val dir = File(context.cacheDir, "exports").apply { mkdirs() }
                                val f = File(dir, doc.fileName)
                                f.writeText(doc.content, Charsets.UTF_8)
                                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f)
                            }
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = doc.mimeType
                                putExtra(Intent.EXTRA_STREAM, uri)
                                putExtra(Intent.EXTRA_SUBJECT, doc.fileName)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            runCatching { context.startActivity(Intent.createChooser(intent, doc.fileName)) }
                            snackbarHostState.showSnackbar("Exported ${doc.fileName}")
                        }
                    }
                ) { Text(stringResource(R.string.action_export)) }
            },
            dismissButton = { TextButton(onClick = { showEncryptExportDialog = false }) { Text(stringResource(R.string.action_cancel)) } }
        )
    }

    // Restore Encrypted .vitalvault.json Dialog
    pendingRestoreVaultText?.let { rawVault ->
        var pass by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { pendingRestoreVaultText = null },
            title = { Text(stringResource(R.string.vault_import_encrypted)) },
            text = {
                OutlinedTextField(
                    value = pass,
                    onValueChange = { pass = it },
                    label = { Text("Passphrase") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true
                )
            },
            confirmButton = {
                Button(
                    enabled = pass.isNotEmpty(),
                    onClick = {
                        val chars = pass.toCharArray()
                        pendingRestoreVaultText = null
                        scope.launch {
                            val res = withContext(Dispatchers.Default) {
                                try {
                                    container.repository.restoreEncryptedVaultBackup(rawVault, chars)
                                } finally {
                                    chars.fill('\u0000')
                                }
                            }
                            when (res) {
                                is VaultDecryptOutcome.Success -> {
                                    runCatching { VitalLogGlanceWidget.refreshAll(context) }
                                    snackbarHostState.showSnackbar("Encrypted Medical Vault restored (${res.createdAtUtc})")
                                }
                                is VaultDecryptOutcome.Failure -> {
                                    snackbarHostState.showSnackbar("Decrypt failed: ${res.error.name}")
                                }
                            }
                        }
                    }
                ) { Text(stringResource(R.string.action_import)) }
            },
            dismissButton = { TextButton(onClick = { pendingRestoreVaultText = null }) { Text(stringResource(R.string.action_cancel)) } }
        )
    }

    // Decrypt VektorLog .vlvault.json Passphrase Dialog
    pendingVektorEncryptedText?.let { rawVektorVault ->
        var pass by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { pendingVektorEncryptedText = null },
            title = { Text("Decrypt VektorLog .vlvault.json") },
            text = {
                OutlinedTextField(
                    value = pass,
                    onValueChange = { pass = it },
                    label = { Text("VektorLog Vault Passphrase") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true
                )
            },
            confirmButton = {
                Button(
                    enabled = pass.isNotEmpty(),
                    onClick = {
                        val chars = pass.toCharArray()
                        pendingVektorEncryptedText = null
                        scope.launch {
                            val res = withContext(Dispatchers.Default) {
                                try {
                                    container.repository.importVektorLogContent(rawVektorVault, chars)
                                } finally {
                                    chars.fill('\u0000')
                                }
                            }
                            if (res != null) {
                                runCatching { VitalLogGlanceWidget.refreshAll(context) }
                                snackbarHostState.showSnackbar("Decrypted VektorLog vault: ${res.importedWorkouts} workouts · CTL ${res.latestCtl.toInt()}")
                            } else {
                                snackbarHostState.showSnackbar("Wrong passphrase or invalid VektorLog vault")
                            }
                        }
                    }
                ) { Text(stringResource(R.string.action_import)) }
            },
            dismissButton = { TextButton(onClick = { pendingVektorEncryptedText = null }) { Text(stringResource(R.string.action_cancel)) } }
        )
    }

    // Set PIN Dialog
    if (showPinDialog) {
        var pin by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showPinDialog = false },
            title = { Text(stringResource(R.string.security_set_pin)) },
            text = {
                OutlinedTextField(
                    value = pin,
                    onValueChange = { if (it.length <= 8 && it.all { ch -> ch.isDigit() }) pin = it },
                    label = { Text("4–8 Digit PIN") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true
                )
            },
            confirmButton = {
                Button(
                    enabled = AppSecurityLockEngine.isValidPinFormat(pin),
                    onClick = {
                        val chosen = pin
                        showPinDialog = false
                        scope.launch {
                            val hash = withContext(Dispatchers.Default) { AppSecurityLockEngine.hashPin(chosen) }
                            container.settingsRepository.setAppLock(enabled = true, pinHash = hash)
                            snackbarHostState.showSnackbar("PIN Vault Lock enabled")
                        }
                    }
                ) { Text(stringResource(R.string.action_save)) }
            },
            dismissButton = { TextButton(onClick = { showPinDialog = false }) { Text(stringResource(R.string.action_cancel)) } }
        )
    }

    // Physiology Profile Dialog
    if (showProfileDialog) {
        var age by remember { mutableStateOf(settings.userAge.toString()) }
        var height by remember { mutableStateOf(settings.userHeightCm.toInt().toString()) }
        var sleepTarget by remember { mutableStateOf(settings.targetSleepHours.toString()) }
        var sex by remember { mutableStateOf(settings.biologicalSex) }
        AlertDialog(
            onDismissRequest = { showProfileDialog = false },
            title = { Text(stringResource(R.string.profile_section_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(age, { age = it }, label = { Text(stringResource(R.string.field_age_years)) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    OutlinedTextField(height, { height = it }, label = { Text(stringResource(R.string.field_height_cm)) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    OutlinedTextField(sleepTarget, { sleepTarget = it }, label = { Text(stringResource(R.string.field_sleep_target_h)) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        BiologicalSex.entries.forEach { s ->
                            FilterChip(selected = sex == s, onClick = { sex = s }, label = { Text(stringResource(s.labelRes()), fontSize = 11.sp) })
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    scope.launch {
                        container.settingsRepository.setUserProfile(
                            age = age.trim().toIntOrNull() ?: settings.userAge,
                            heightCm = FormatUtils.parseLocaleFloat(height) ?: settings.userHeightCm,
                            sex = sex,
                            targetSleepHours = FormatUtils.parseLocaleFloat(sleepTarget) ?: settings.targetSleepHours
                        )
                    }
                    showProfileDialog = false
                }) { Text(stringResource(R.string.action_save)) }
            },
            dismissButton = { TextButton(onClick = { showProfileDialog = false }) { Text(stringResource(R.string.action_cancel)) } }
        )
    }
}
