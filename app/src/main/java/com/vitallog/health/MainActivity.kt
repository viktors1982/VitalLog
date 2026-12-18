package com.vitallog.health

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitallog.health.data.prefs.VitalLogSettings
import com.vitallog.health.ui.navigation.VitalLogRoot
import com.vitallog.health.ui.theme.VitalLogTheme
import com.vitallog.health.util.AppLocaleManager
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private var rationaleRequested = mutableStateOf(false)

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocaleManager.wrapContext(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Default FLAG_SECURE immediately on Activity creation until DataStore confirms otherwise
        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE
        )
        checkRationaleIntent(intent)

        val container = (application as VitalLogApp).container

        setContent {
            val loadedSettings by container.settingsRepository.settingsFlow
                .collectAsStateWithLifecycle(initialValue = null)
            val isLocked by container.lockSession.isLocked.collectAsStateWithLifecycle()
            val scope = rememberCoroutineScope()
            val lifecycleOwner = LocalLifecycleOwner.current
            val latestSettings by rememberUpdatedState(loadedSettings)

            // Apply FLAG_SECURE screenshot & recents protection dynamically once settings load
            LaunchedEffect(loadedSettings?.flagSecureEnabled) {
                val secure = loadedSettings?.flagSecureEnabled ?: true
                if (secure) {
                    window.setFlags(
                        WindowManager.LayoutParams.FLAG_SECURE,
                        WindowManager.LayoutParams.FLAG_SECURE
                    )
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            }

            // Initialize cold-start lock state on first DataStore load (never kicks user out when enabling PIN later)
            LaunchedEffect(loadedSettings?.appLockEnabled, loadedSettings?.appLockPinHash) {
                val s = loadedSettings ?: return@LaunchedEffect
                container.lockSession.onFirstSettingsLoaded(
                    appLockEnabled = s.appLockEnabled,
                    hasPin = s.appLockPinHash.isNotBlank()
                )
            }

            // Auto-lock on background/resume timeout (ignores configuration-change Activity recreations)
            DisposableEffect(lifecycleOwner) {
                val observer = LifecycleEventObserver { _, event ->
                    when (event) {
                        Lifecycle.Event.ON_STOP -> {
                            if (!isChangingConfigurations) {
                                container.lockSession.onBackgrounded()
                            }
                        }
                        Lifecycle.Event.ON_START -> {
                            val s = latestSettings ?: return@LifecycleEventObserver
                            container.lockSession.onForegrounded(
                                appLockEnabled = s.appLockEnabled,
                                hasPin = s.appLockPinHash.isNotBlank(),
                                timeoutSeconds = s.appLockTimeoutSec
                            )
                        }
                        else -> Unit
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }

            val settings: VitalLogSettings? = loadedSettings
            if (settings == null) {
                // Pure OLED black privacy shield until DataStore emits — prevents cold-start data flash
                Box(modifier = Modifier.fillMaxSize().background(Color.Black))
            } else {
                val effectiveLocked = isLocked ||
                    (!container.lockSession.isInitialized && settings.appLockEnabled && settings.appLockPinHash.isNotBlank())
                VitalLogTheme(themeMode = settings.themeMode) {
                    VitalLogRoot(
                        container = container,
                        settings = settings,
                        isLocked = effectiveLocked,
                        showHealthRationaleDialog = rationaleRequested.value,
                        onDismissHealthRationale = { rationaleRequested.value = false },
                        onShowHealthRationale = { rationaleRequested.value = true },
                        onRequestImmediateLock = { container.lockSession.lockNow() },
                        onUpdateLockout = { fails, until ->
                            scope.launch { container.settingsRepository.updatePinLockoutState(fails, until) }
                        },
                        onUnlocked = { container.lockSession.unlock() }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        checkRationaleIntent(intent)
    }

    private fun checkRationaleIntent(intent: Intent?) {
        val action = intent?.action ?: return
        if (action == "androidx.health.ACTION_SHOW_PERMISSIONS_RATIONALE" ||
            action == Intent.ACTION_VIEW_PERMISSION_USAGE
        ) {
            rationaleRequested.value = true
        }
    }
}
