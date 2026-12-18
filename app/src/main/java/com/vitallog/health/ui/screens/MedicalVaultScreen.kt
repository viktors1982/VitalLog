package com.vitallog.health.ui.screens

import android.content.Intent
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.LocalHospital
import androidx.compose.material.icons.filled.Medication
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.WarningAmber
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
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitallog.health.R
import com.vitallog.health.VitalLogContainer
import com.vitallog.health.data.model.MedicalVaultCategory
import com.vitallog.health.data.prefs.VitalLogSettings
import com.vitallog.health.domain.ClinicalBiometricsEngine
import com.vitallog.health.domain.ClinicalExportEngine
import com.vitallog.health.domain.ExportDocument
import com.vitallog.health.domain.FlightLogSynergyEngine
import com.vitallog.health.domain.LabBiomarkerEngine
import com.vitallog.health.domain.MedicalVaultCryptoEngine
import com.vitallog.health.domain.RecoveryReadinessEngine
import com.vitallog.health.domain.SleepAnalyticsEngine
import com.vitallog.health.ui.components.CosmicRadiationLedgerCard
import com.vitallog.health.ui.components.rememberResumeTick
import com.vitallog.health.ui.labelRes
import com.vitallog.health.ui.theme.VitalColors
import com.vitallog.health.util.FormatUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

private enum class VaultDialog {
    NONE, ICE, MED, LAB, RECORD
}

@Composable
fun MedicalVaultScreen(
    container: VitalLogContainer,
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
    val medications by container.repository.medicationsFlow.collectAsStateWithLifecycle(emptyList())
    val doseLogs by container.repository.doseLogsFlow.collectAsStateWithLifecycle(emptyList())
    val labResults by container.repository.labResultsFlow.collectAsStateWithLifecycle(emptyList())
    val vaultItemsAsc by container.repository.vaultItemsAscFlow.collectAsStateWithLifecycle(emptyList())

    val evaluatedLabs = remember(labResults, settings.biologicalSex) {
        LabBiomarkerEngine.evaluateAll(labResults, settings.biologicalSex)
    }
    val derivedRatios = remember(labResults) {
        LabBiomarkerEngine.computeDerivedRatios(labResults)
    }
    val availablePanels = remember(labResults) {
        labResults.mapNotNull { LabBiomarkerEngine.findSpec(it.biomarkerCode)?.panel }.distinct()
    }
    var selectedLabPanel by remember { mutableStateOf<String?>(null) }
    val effectiveLabPanel = selectedLabPanel?.takeIf { it in availablePanels }
    val filteredLabs = remember(evaluatedLabs, effectiveLabPanel) {
        if (effectiveLabPanel == null) evaluatedLabs
        else evaluatedLabs.filter { LabBiomarkerEngine.findSpec(it.entity.biomarkerCode)?.panel == effectiveLabPanel }
    }
    val chainReport = remember(vaultItemsAsc) {
        MedicalVaultCryptoEngine.verifyRecordChain(vaultItemsAsc)
    }
    val resumeTick = rememberResumeTick()
    val flightSynergy = remember(flightExposures, resumeTick) {
        FlightLogSynergyEngine.evaluate(flightExposures)
    }

    var dialog by remember { mutableStateOf(VaultDialog.NONE) }

    fun shareExportDocument(doc: ExportDocument) {
        scope.launch {
            val uri = withContext(Dispatchers.IO) {
                val dir = File(context.cacheDir, "exports").apply { mkdirs() }
                val file = File(dir, doc.fileName)
                file.writeText(doc.content, Charsets.UTF_8)
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            }
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = doc.mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, doc.fileName)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            runCatching { context.startActivity(Intent.createChooser(intent, doc.fileName)) }
                .onFailure { snackbarHostState.showSnackbar("Saved ${doc.fileName}") }
        }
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.vault_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = VitalColors.TealBright
                    )
                    Icon(
                        imageVector = if (chainReport.valid) Icons.Filled.VerifiedUser else Icons.Filled.WarningAmber,
                        contentDescription = null,
                        tint = if (chainReport.valid) VitalColors.Emerald else VitalColors.Coral
                    )
                }
            }

            // Emergency ICE Card
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    border = BorderStroke(1.dp, VitalColors.Coral.copy(alpha = 0.5f))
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
                                Icon(Icons.Filled.LocalHospital, null, tint = VitalColors.Coral)
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.vault_ice_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            }
                            TextButton(onClick = { dialog = VaultDialog.ICE }) {
                                Text(stringResource(R.string.vault_edit_ice), fontSize = 12.sp)
                            }
                        }
                        val contactDisplay = listOf(settings.iceContactName.ifBlank { "—" }, settings.iceContactPhone)
                            .filter { it.isNotBlank() }
                            .joinToString(" ")
                        Text(
                            text = stringResource(
                                R.string.vault_ice_blood_contact,
                                settings.bloodType.ifBlank { "—" },
                                contactDisplay
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (settings.iceAllergiesSummary.isNotBlank()) {
                            Text(
                                stringResource(R.string.vault_ice_allergies, settings.iceAllergiesSummary),
                                style = MaterialTheme.typography.bodySmall,
                                color = VitalColors.Coral
                            )
                        }
                        if (settings.iceMedicalConditions.isNotBlank()) {
                            Text(
                                stringResource(R.string.vault_ice_conditions, settings.iceMedicalConditions),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Clinical Reports Export Row
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(onClick = {
                        val readiness = RecoveryReadinessEngine.evaluate(
                            hrvSessions = hrvSessions,
                            vitals = vitals,
                            sleepLogs = sleepLogs,
                            externalLoadDays = loadDays,
                            targetSleepHours = settings.targetSleepHours,
                            flightExposures = flightExposures
                        )
                        val bp = ClinicalBiometricsEngine.summarizeBloodPressure(vitals)
                        val body = ClinicalBiometricsEngine.summarizeBodyMetrics(vitals, settings.userHeightCm, settings.userAge, settings.biologicalSex)
                        val sleep = SleepAnalyticsEngine.summarize(sleepLogs, settings.targetSleepHours, activeJetLag = readiness.flightSynergy.circadianRecovery)
                        val doc = ClinicalExportEngine.exportPhysicianMarkdownReport(
                            readiness, bp, body, sleep, medications, evaluatedLabs, vaultItemsAsc, settings
                        )
                        shareExportDocument(doc)
                    }) {
                        Icon(Icons.Filled.Share, null, Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.vault_export_physician), fontSize = 11.sp)
                    }
                    OutlinedButton(onClick = {
                        val doc = ClinicalExportEngine.exportFhirBundleJson(vitals, hrvSessions, medications, labResults)
                        shareExportDocument(doc)
                    }) {
                        Text(stringResource(R.string.vault_export_fhir), fontSize = 11.sp)
                    }
                    OutlinedButton(onClick = {
                        val doc = ClinicalExportEngine.exportVitalsCsv(vitals, hrvSessions)
                        shareExportDocument(doc)
                    }) {
                        Text(stringResource(R.string.vault_export_csv), fontSize = 11.sp)
                    }
                }
            }

            // Ionizing Cosmic Radiation Exposure Ledger (FlightLog Synergy)
            item {
                CosmicRadiationLedgerCard(summary = flightSynergy)
            }

            // Medications & Adherence
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Medication, null, tint = VitalColors.TealBright, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.vault_meds_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    }
                    TextButton(onClick = { dialog = VaultDialog.MED }) {
                        Icon(Icons.Filled.Add, null, Modifier.size(16.dp))
                        Text(stringResource(R.string.action_add), fontSize = 12.sp)
                    }
                }
            }
            items(medications, key = { "med_${it.id}" }) { med ->
                val (takenCount7d, skippedCount7d) = remember(doseLogs, med.id) {
                    val cutoff = System.currentTimeMillis() - 7L * 86_400_000L
                    val recent = doseLogs.filter { it.medicationId == med.id && it.takenAtMs >= cutoff }
                    recent.count { !it.skipped } to recent.count { it.skipped }
                }
                val totalLogged7d = takenCount7d + skippedCount7d
                val adherenceText = if (totalLogged7d > 0) {
                    val pct = (takenCount7d * 100) / totalLogged7d
                    "7d: $takenCount7d/$totalLogged7d ($pct%)"
                } else {
                    stringResource(R.string.vault_med_7d_none)
                }
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${med.name} · ${med.dosage}" + if (!med.active) " (${stringResource(R.string.vault_med_paused)})" else "",
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (med.active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    "${med.scheduleText} · $adherenceText",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { scope.launch { container.repository.deleteMedication(med.id) } }) {
                                Icon(Icons.Filled.DeleteOutline, contentDescription = stringResource(R.string.action_delete))
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        container.repository.logMedicationDose(med.id, skipped = false)
                                        snackbarHostState.showSnackbar(context.getString(R.string.vault_med_logged, med.name))
                                    }
                                },
                                enabled = med.active,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Icon(Icons.Filled.Check, null, Modifier.size(14.dp))
                                Spacer(Modifier.width(3.dp))
                                Text(stringResource(R.string.vault_mark_taken), fontSize = 11.sp, maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        container.repository.logMedicationDose(med.id, skipped = true)
                                        snackbarHostState.showSnackbar(context.getString(R.string.vault_med_skipped_msg, med.name))
                                    }
                                },
                                enabled = med.active,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Text(stringResource(R.string.vault_mark_skipped), fontSize = 11.sp, maxLines = 1)
                            }
                            TextButton(
                                onClick = { scope.launch { container.repository.toggleMedicationActive(med) } },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    stringResource(if (med.active) R.string.vault_med_pause else R.string.vault_med_resume),
                                    fontSize = 11.sp,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }

            // Lab Biomarkers
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Science, null, tint = VitalColors.Cyan, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.vault_labs_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        }
                        TextButton(onClick = { dialog = VaultDialog.LAB }) {
                            Icon(Icons.Filled.Add, null, Modifier.size(16.dp))
                            Text(stringResource(R.string.action_add), fontSize = 12.sp)
                        }
                    }
                    if (availablePanels.size > 1) {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            FilterChip(
                                selected = effectiveLabPanel == null,
                                onClick = { selectedLabPanel = null },
                                label = { Text(stringResource(R.string.vault_panel_all), fontSize = 11.sp) }
                            )
                            availablePanels.forEach { panel ->
                                FilterChip(
                                    selected = effectiveLabPanel == panel,
                                    onClick = { selectedLabPanel = panel },
                                    label = { Text(panel, fontSize = 11.sp) }
                                )
                            }
                        }
                    }
                }
            }
            if (derivedRatios.isNotEmpty()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        border = BorderStroke(1.dp, VitalColors.Cyan.copy(alpha = 0.4f))
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.vault_derived_ratios_title),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = VitalColors.Cyan
                            )
                            for (ratio in derivedRatios) {
                                val rColor = VitalColors.forLabFlag(ratio.flag)
                                val flagLabel = stringResource(ratio.flag.labelRes())
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${ratio.displayName} (${ratio.referenceNote})",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = String.format(Locale.US, "%.2f %s · %s", ratio.value, ratio.unit, flagLabel),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = rColor,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            }
            items(filteredLabs.take(25), key = { "lab_${it.entity.id}" }) { eval ->
                val flagColor = VitalColors.forLabFlag(eval.flag)
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    border = BorderStroke(1.dp, flagColor.copy(alpha = 0.4f))
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            val deltaStr = eval.deltaFromPrevious?.let { String.format(Locale.US, " (Δ%+.2f)", it) }.orEmpty()
                            Text(
                                text = String.format(Locale.US, "%s: %.2f %s%s", eval.entity.displayName, eval.entity.value, eval.entity.unit, deltaStr),
                                fontWeight = FontWeight.SemiBold,
                                color = flagColor
                            )
                            val flagLabel = stringResource(eval.flag.labelRes())
                            val refStr = if (eval.effectiveLow != null && eval.effectiveHigh != null) {
                                String.format(Locale.US, "Ref %.1f–%.1f · %s", eval.effectiveLow, eval.effectiveHigh, flagLabel)
                            } else flagLabel
                            Text(
                                text = "$refStr · ${FormatUtils.formatDateShort(eval.entity.testedAtMs)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { scope.launch { container.repository.deleteLabResult(eval.entity.id) } }) {
                            Icon(Icons.Filled.DeleteOutline, contentDescription = stringResource(R.string.action_delete))
                        }
                    }
                }
            }

            // SHA-256 Tamper-Evident Clinical Records Chain
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.vault_records_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(
                            text = (if (chainReport.valid) stringResource(R.string.vault_chain_valid) else stringResource(R.string.vault_chain_broken)) +
                                " · Head #${chainReport.chainHeadHashShort}",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (chainReport.valid) VitalColors.Emerald else VitalColors.Coral
                        )
                    }
                    TextButton(onClick = { dialog = VaultDialog.RECORD }) {
                        Icon(Icons.Filled.Add, null, Modifier.size(16.dp))
                        Text(stringResource(R.string.action_add), fontSize = 12.sp)
                    }
                }
            }
            items(vaultItemsAsc.reversed(), key = { "vault_${it.id}" }) { item ->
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
                            Text("[${item.category.name}] ${item.title}", fontWeight = FontWeight.SemiBold)
                            if (item.details.isNotBlank()) {
                                Text(item.details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(
                                "${FormatUtils.formatDateShort(item.recordedAtMs)} · SHA-256 ${item.recordHashSha256.take(10)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = VitalColors.TealBright
                            )
                        }
                        IconButton(onClick = { scope.launch { container.repository.deleteMedicalVaultItemAndReseal(item.id) } }) {
                            Icon(Icons.Filled.DeleteOutline, contentDescription = stringResource(R.string.action_delete))
                        }
                    }
                }
            }
        }
    }

    // Vault Dialogs
    when (dialog) {
        VaultDialog.ICE -> {
            var blood by remember { mutableStateOf(settings.bloodType) }
            var contact by remember { mutableStateOf(settings.iceContactName) }
            var phone by remember { mutableStateOf(settings.iceContactPhone) }
            var allergies by remember { mutableStateOf(settings.iceAllergiesSummary) }
            var conditions by remember { mutableStateOf(settings.iceMedicalConditions) }
            AlertDialog(
                onDismissRequest = { dialog = VaultDialog.NONE },
                title = { Text(stringResource(R.string.vault_ice_title)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(blood, { blood = it }, label = { Text("Blood Type (e.g. A+)") })
                        OutlinedTextField(contact, { contact = it }, label = { Text("Emergency Contact Name") })
                        OutlinedTextField(phone, { phone = it }, label = { Text("Emergency Phone") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
                        OutlinedTextField(allergies, { allergies = it }, label = { Text("Critical Allergies") })
                        OutlinedTextField(conditions, { conditions = it }, label = { Text("Medical Conditions") })
                    }
                },
                confirmButton = {
                    Button(onClick = {
                        scope.launch {
                            container.settingsRepository.setIceProfile(blood, contact, phone, allergies, conditions, settings.iceOrganDonor)
                        }
                        dialog = VaultDialog.NONE
                    }) { Text(stringResource(R.string.action_save)) }
                },
                dismissButton = { TextButton(onClick = { dialog = VaultDialog.NONE }) { Text(stringResource(R.string.action_cancel)) } }
            )
        }
        VaultDialog.MED -> {
            var name by remember { mutableStateOf("") }
            var dosage by remember { mutableStateOf("") }
            var schedule by remember { mutableStateOf("Daily · 08:00") }
            AlertDialog(
                onDismissRequest = { dialog = VaultDialog.NONE },
                title = { Text(stringResource(R.string.vault_add_med)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(name, { name = it }, label = { Text("Medication / Supplement") })
                        OutlinedTextField(dosage, { dosage = it }, label = { Text("Dosage (e.g. 500 mg)") })
                        OutlinedTextField(schedule, { schedule = it }, label = { Text("Schedule") })
                    }
                },
                confirmButton = {
                    Button(onClick = {
                        if (name.isNotBlank()) {
                            scope.launch { container.repository.addMedication(name, dosage, schedule) }
                            dialog = VaultDialog.NONE
                        }
                    }) { Text(stringResource(R.string.action_save)) }
                },
                dismissButton = { TextButton(onClick = { dialog = VaultDialog.NONE }) { Text(stringResource(R.string.action_cancel)) } }
            )
        }
        VaultDialog.LAB -> {
            var selectedSpec by remember { mutableStateOf(LabBiomarkerEngine.catalog.first()) }
            var valueText by remember { mutableStateOf("") }
            var labName by remember { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { dialog = VaultDialog.NONE },
                title = { Text(stringResource(R.string.vault_add_lab)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            LabBiomarkerEngine.catalog.forEach { spec ->
                                FilterChip(
                                    selected = selectedSpec.code == spec.code,
                                    onClick = { selectedSpec = spec },
                                    label = { Text(spec.displayName, fontSize = 11.sp) }
                                )
                            }
                        }
                        Text(
                            text = "Ref: ${selectedSpec.refLow(settings.biologicalSex)}–${selectedSpec.refHigh(settings.biologicalSex)} ${selectedSpec.unit}",
                            style = MaterialTheme.typography.labelSmall,
                            color = VitalColors.TealBright
                        )
                        OutlinedTextField(
                            valueText,
                            { valueText = it },
                            label = { Text("Value (${selectedSpec.unit})") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                        )
                        OutlinedTextField(labName, { labName = it }, label = { Text("Clinic / Lab (optional)") })
                    }
                },
                confirmButton = {
                    Button(onClick = {
                        val v = FormatUtils.parseLocaleFloat(valueText)
                        if (v != null && v >= 0f) {
                            scope.launch {
                                container.repository.addLabResult(
                                    biomarkerCode = selectedSpec.code,
                                    displayName = selectedSpec.displayName,
                                    value = v,
                                    unit = selectedSpec.unit,
                                    refLow = selectedSpec.refLow(settings.biologicalSex),
                                    refHigh = selectedSpec.refHigh(settings.biologicalSex),
                                    labName = labName
                                )
                            }
                            dialog = VaultDialog.NONE
                        }
                    }) { Text(stringResource(R.string.action_save)) }
                },
                dismissButton = { TextButton(onClick = { dialog = VaultDialog.NONE }) { Text(stringResource(R.string.action_cancel)) } }
            )
        }
        VaultDialog.RECORD -> {
            var category by remember { mutableStateOf(MedicalVaultCategory.CLINICAL_NOTE) }
            var title by remember { mutableStateOf("") }
            var details by remember { mutableStateOf("") }
            var clinic by remember { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { dialog = VaultDialog.NONE },
                title = { Text(stringResource(R.string.vault_add_record)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            MedicalVaultCategory.entries.forEach { cat ->
                                FilterChip(
                                    selected = category == cat,
                                    onClick = { category = cat },
                                    label = { Text(cat.name, fontSize = 11.sp) }
                                )
                            }
                        }
                        OutlinedTextField(title, { title = it }, label = { Text("Title") })
                        OutlinedTextField(details, { details = it }, label = { Text("Clinical Details") })
                        OutlinedTextField(clinic, { clinic = it }, label = { Text("Doctor / Clinic") })
                    }
                },
                confirmButton = {
                    Button(onClick = {
                        if (title.isNotBlank()) {
                            scope.launch {
                                container.repository.addMedicalVaultItem(category, title, details, issuerOrClinic = clinic)
                            }
                            dialog = VaultDialog.NONE
                        }
                    }) { Text(stringResource(R.string.action_save)) }
                },
                dismissButton = { TextButton(onClick = { dialog = VaultDialog.NONE }) { Text(stringResource(R.string.action_cancel)) } }
            )
        }
        VaultDialog.NONE -> Unit
    }
}
