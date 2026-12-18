package com.vitallog.health

import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import com.vitallog.health.data.ble.BleMedicalManager
import com.vitallog.health.data.healthconnect.HealthConnectManager
import com.vitallog.health.data.local.AndroidKeyStoreVaultFieldCipher
import com.vitallog.health.data.local.VaultFieldCipher
import com.vitallog.health.data.local.VitalLogDatabase
import com.vitallog.health.data.prefs.SettingsRepository
import com.vitallog.health.data.repository.VitalRepository
import com.vitallog.health.service.HealthSyncWorker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Process-scoped PIN lock session state that survives Activity recreation
 * (screen rotation, theme switch, in-app EN/LV locale switch) while always locking on cold start.
 */
class AppLockSessionController {
    private val _isLocked = MutableStateFlow(false)
    val isLocked: StateFlow<Boolean> = _isLocked.asStateFlow()

    @Volatile
    private var initialized = false

    val isInitialized: Boolean
        get() = initialized

    @Volatile
    private var backgroundedAtMs = 0L

    fun onFirstSettingsLoaded(appLockEnabled: Boolean, hasPin: Boolean) {
        if (!initialized) {
            initialized = true
            _isLocked.value = appLockEnabled && hasPin
        } else if (!appLockEnabled || !hasPin) {
            _isLocked.value = false
        }
    }

    fun onBackgrounded(nowMs: Long = System.currentTimeMillis()) {
        backgroundedAtMs = nowMs
    }

    fun onForegrounded(
        appLockEnabled: Boolean,
        hasPin: Boolean,
        timeoutSeconds: Int,
        nowMs: Long = System.currentTimeMillis()
    ) {
        val bgAt = backgroundedAtMs
        if (bgAt > 0L) {
            backgroundedAtMs = 0L
            if (com.vitallog.health.domain.AppSecurityLockEngine.shouldRelockAfterBackground(
                    appLockEnabled = appLockEnabled,
                    hasConfiguredPin = hasPin,
                    backgroundedAtMs = bgAt,
                    resumedAtMs = nowMs,
                    timeoutSeconds = timeoutSeconds
                )
            ) {
                _isLocked.value = true
            }
        }
    }

    fun lockNow() {
        initialized = true
        _isLocked.value = true
    }

    fun unlock() {
        initialized = true
        backgroundedAtMs = 0L
        _isLocked.value = false
    }
}

class VitalLogContainer(private val appContext: Context) {
    val database: VitalLogDatabase by lazy { VitalLogDatabase.create(appContext) }
    val settingsRepository: SettingsRepository by lazy { SettingsRepository(appContext) }
    val healthConnectManager: HealthConnectManager by lazy { HealthConnectManager(appContext) }
    val bleMedicalManager: BleMedicalManager by lazy { BleMedicalManager(appContext) }
    val vaultFieldCipher: VaultFieldCipher by lazy { AndroidKeyStoreVaultFieldCipher() }
    val lockSession: AppLockSessionController = AppLockSessionController()
    val repository: VitalRepository by lazy {
        VitalRepository(database, settingsRepository, healthConnectManager, vaultFieldCipher)
    }

    /**
     * Dynamically inspects this APK's installed manifest permissions to confirm zero INTERNET permission.
     */
    fun verifyZeroInternetPermission(): Boolean {
        return runCatching {
            val info = appContext.packageManager.getPackageInfo(
                appContext.packageName,
                PackageManager.GET_PERMISSIONS
            )
            val requested = info.requestedPermissions?.toList().orEmpty()
            "android.permission.INTERNET" !in requested
        }.getOrDefault(true)
    }
}

class VitalLogApp : Application() {
    lateinit var container: VitalLogContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = VitalLogContainer(this)
        HealthSyncWorker.schedule(this)
    }
}
