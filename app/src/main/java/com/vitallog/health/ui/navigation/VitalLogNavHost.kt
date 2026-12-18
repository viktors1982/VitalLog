package com.vitallog.health.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import com.vitallog.health.R
import com.vitallog.health.VitalLogContainer
import com.vitallog.health.data.prefs.VitalLogSettings
import com.vitallog.health.ui.components.AppLockGate
import com.vitallog.health.ui.screens.HrvBleLabScreen
import com.vitallog.health.ui.screens.MedicalVaultScreen
import com.vitallog.health.ui.screens.ReadinessScreen
import com.vitallog.health.ui.screens.SettingsScreen
import com.vitallog.health.ui.screens.VitalsTrendsScreen

@Composable
fun VitalLogRoot(
    container: VitalLogContainer,
    settings: VitalLogSettings,
    isLocked: Boolean,
    showHealthRationaleDialog: Boolean,
    onDismissHealthRationale: () -> Unit,
    onShowHealthRationale: () -> Unit,
    onRequestImmediateLock: () -> Unit,
    onUpdateLockout: (Int, Long) -> Unit,
    onUnlocked: () -> Unit
) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }

    val lockGateActive = isLocked && settings.appLockEnabled && settings.appLockPinHash.isNotBlank()

    Box(modifier = Modifier.fillMaxSize()) {
        if (lockGateActive) {
            AppLockGate(
                storedPinHash = settings.appLockPinHash,
                failedAttempts = settings.appLockFailedAttempts,
                lockedUntilEpochMs = settings.appLockLockedUntilMs,
                onUpdateLockout = onUpdateLockout,
                onUnlocked = onUnlocked
            )
        } else {
            Scaffold(
                bottomBar = {
                    NavigationBar {
                        NavigationBarItem(
                            selected = selectedTab == 0,
                            onClick = { selectedTab = 0 },
                            icon = { Icon(Icons.Filled.HealthAndSafety, null) },
                            label = { Text(stringResource(R.string.nav_readiness), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        )
                        NavigationBarItem(
                            selected = selectedTab == 1,
                            onClick = { selectedTab = 1 },
                            icon = { Icon(Icons.Filled.MonitorHeart, null) },
                            label = { Text(stringResource(R.string.nav_hrv_lab), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        )
                        NavigationBarItem(
                            selected = selectedTab == 2,
                            onClick = { selectedTab = 2 },
                            icon = { Icon(Icons.Filled.Favorite, null) },
                            label = { Text(stringResource(R.string.nav_vitals), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        )
                        NavigationBarItem(
                            selected = selectedTab == 3,
                            onClick = { selectedTab = 3 },
                            icon = { Icon(Icons.Filled.Lock, null) },
                            label = { Text(stringResource(R.string.nav_vault), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        )
                        NavigationBarItem(
                            selected = selectedTab == 4,
                            onClick = { selectedTab = 4 },
                            icon = { Icon(Icons.Filled.Settings, null) },
                            label = { Text(stringResource(R.string.nav_settings), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        )
                    }
                }
            ) { innerPadding ->
                val mod = Modifier.padding(innerPadding)
                when (selectedTab) {
                    0 -> ReadinessScreen(
                        container = container,
                        onNavigateToHrvLab = { selectedTab = 1 },
                        onNavigateToVitals = { selectedTab = 2 },
                        onNavigateToSettings = { selectedTab = 4 },
                        modifier = mod
                    )
                    1 -> HrvBleLabScreen(container = container, modifier = mod)
                    2 -> VitalsTrendsScreen(container = container, modifier = mod)
                    3 -> MedicalVaultScreen(container = container, modifier = mod)
                    else -> SettingsScreen(
                        container = container,
                        onRequestImmediateLock = onRequestImmediateLock,
                        onShowHealthRationale = onShowHealthRationale,
                        modifier = mod
                    )
                }
            }
        }

        if (showHealthRationaleDialog) {
            AlertDialog(
                onDismissRequest = onDismissHealthRationale,
                title = { Text(stringResource(R.string.hc_rationale_title)) },
                text = { Text(stringResource(R.string.hc_rationale_body)) },
                confirmButton = {
                    TextButton(onClick = onDismissHealthRationale) {
                        Text(stringResource(R.string.action_close))
                    }
                }
            )
        }
    }
}
