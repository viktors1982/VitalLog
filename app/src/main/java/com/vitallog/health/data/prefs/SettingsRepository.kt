package com.vitallog.health.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.vitallog.health.data.model.AppThemeMode
import com.vitallog.health.data.model.BiologicalSex
import com.vitallog.health.data.model.BreathingPattern
import com.vitallog.health.data.model.UnitSystem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.vitalLogDataStore: DataStore<Preferences> by preferencesDataStore(name = "vitallog_settings")

data class VitalLogSettings(
    val themeMode: AppThemeMode = AppThemeMode.OLED_BLACK,
    val unitSystem: UnitSystem = UnitSystem.METRIC,
    val userAge: Int = 34,
    val userHeightCm: Float = 178f,
    val biologicalSex: BiologicalSex = BiologicalSex.UNSPECIFIED,
    val targetSleepHours: Float = 7.75f,
    val hrvCaptureDurationSec: Int = 60,
    val breathingPattern: BreathingPattern = BreathingPattern.RESONANCE_6BPM,
    val flagSecureEnabled: Boolean = true,
    val appLockEnabled: Boolean = false,
    val appLockPinHash: String = "",
    val appLockTimeoutSec: Int = 60,
    val appLockFailedAttempts: Int = 0,
    val appLockLockedUntilMs: Long = 0L,
    val bloodType: String = "",
    val iceContactName: String = "",
    val iceContactPhone: String = "",
    val iceAllergiesSummary: String = "",
    val iceMedicalConditions: String = "",
    val iceOrganDonor: Boolean = false,
    val healthConnectAutoSync: Boolean = true,
    val lastHealthConnectSyncMs: Long = 0L,
    val lastVaultExportMs: Long = 0L,
    val lastVektorLogImportMs: Long = 0L,
    val lastFlightLogImportMs: Long = 0L
)

class SettingsRepository(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val UNIT_SYSTEM = stringPreferencesKey("unit_system")
        val USER_AGE = intPreferencesKey("user_age")
        val USER_HEIGHT_CM = floatPreferencesKey("user_height_cm")
        val BIOLOGICAL_SEX = stringPreferencesKey("biological_sex")
        val TARGET_SLEEP_HOURS = floatPreferencesKey("target_sleep_hours")
        val HRV_CAPTURE_DURATION_SEC = intPreferencesKey("hrv_capture_duration_sec")
        val BREATHING_PATTERN = stringPreferencesKey("breathing_pattern")
        val FLAG_SECURE_ENABLED = booleanPreferencesKey("flag_secure_enabled")
        val APP_LOCK_ENABLED = booleanPreferencesKey("app_lock_enabled")
        val APP_LOCK_PIN_HASH = stringPreferencesKey("app_lock_pin_hash")
        val APP_LOCK_TIMEOUT_SEC = intPreferencesKey("app_lock_timeout_sec")
        val APP_LOCK_FAILED_ATTEMPTS = intPreferencesKey("app_lock_failed_attempts")
        val APP_LOCK_LOCKED_UNTIL_MS = longPreferencesKey("app_lock_locked_until_ms")
        val BLOOD_TYPE = stringPreferencesKey("blood_type")
        val ICE_CONTACT_NAME = stringPreferencesKey("ice_contact_name")
        val ICE_CONTACT_PHONE = stringPreferencesKey("ice_contact_phone")
        val ICE_ALLERGIES_SUMMARY = stringPreferencesKey("ice_allergies_summary")
        val ICE_MEDICAL_CONDITIONS = stringPreferencesKey("ice_medical_conditions")
        val ICE_ORGAN_DONOR = booleanPreferencesKey("ice_organ_donor")
        val HEALTH_CONNECT_AUTO_SYNC = booleanPreferencesKey("health_connect_auto_sync")
        val LAST_HEALTH_CONNECT_SYNC_MS = longPreferencesKey("last_health_connect_sync_ms")
        val LAST_VAULT_EXPORT_MS = longPreferencesKey("last_vault_export_ms")
        val LAST_VEKTORLOG_IMPORT_MS = longPreferencesKey("last_vektorlog_import_ms")
        val LAST_FLIGHTLOG_IMPORT_MS = longPreferencesKey("last_flightlog_import_ms")
    }

    val settingsFlow: Flow<VitalLogSettings> = context.vitalLogDataStore.data.map { p ->
        VitalLogSettings(
            themeMode = AppThemeMode.entries.firstOrNull { it.name == p[Keys.THEME_MODE] }
                ?: AppThemeMode.OLED_BLACK,
            unitSystem = UnitSystem.entries.firstOrNull { it.name == p[Keys.UNIT_SYSTEM] }
                ?: UnitSystem.METRIC,
            userAge = (p[Keys.USER_AGE] ?: 34).coerceIn(10, 120),
            userHeightCm = (p[Keys.USER_HEIGHT_CM] ?: 178f).coerceIn(90f, 240f),
            biologicalSex = BiologicalSex.entries.firstOrNull { it.name == p[Keys.BIOLOGICAL_SEX] }
                ?: BiologicalSex.UNSPECIFIED,
            targetSleepHours = (p[Keys.TARGET_SLEEP_HOURS] ?: 7.75f).coerceIn(4f, 12f),
            hrvCaptureDurationSec = (p[Keys.HRV_CAPTURE_DURATION_SEC] ?: 60).coerceIn(30, 300),
            breathingPattern = BreathingPattern.entries.firstOrNull { it.name == p[Keys.BREATHING_PATTERN] }
                ?: BreathingPattern.RESONANCE_6BPM,
            flagSecureEnabled = p[Keys.FLAG_SECURE_ENABLED] ?: true,
            appLockEnabled = p[Keys.APP_LOCK_ENABLED] ?: false,
            appLockPinHash = p[Keys.APP_LOCK_PIN_HASH] ?: "",
            appLockTimeoutSec = (p[Keys.APP_LOCK_TIMEOUT_SEC] ?: 60).coerceIn(0, 1800),
            appLockFailedAttempts = p[Keys.APP_LOCK_FAILED_ATTEMPTS] ?: 0,
            appLockLockedUntilMs = p[Keys.APP_LOCK_LOCKED_UNTIL_MS] ?: 0L,
            bloodType = p[Keys.BLOOD_TYPE] ?: "",
            iceContactName = p[Keys.ICE_CONTACT_NAME] ?: "",
            iceContactPhone = p[Keys.ICE_CONTACT_PHONE] ?: "",
            iceAllergiesSummary = p[Keys.ICE_ALLERGIES_SUMMARY] ?: "",
            iceMedicalConditions = p[Keys.ICE_MEDICAL_CONDITIONS] ?: "",
            iceOrganDonor = p[Keys.ICE_ORGAN_DONOR] ?: false,
            healthConnectAutoSync = p[Keys.HEALTH_CONNECT_AUTO_SYNC] ?: true,
            lastHealthConnectSyncMs = p[Keys.LAST_HEALTH_CONNECT_SYNC_MS] ?: 0L,
            lastVaultExportMs = p[Keys.LAST_VAULT_EXPORT_MS] ?: 0L,
            lastVektorLogImportMs = p[Keys.LAST_VEKTORLOG_IMPORT_MS] ?: 0L,
            lastFlightLogImportMs = p[Keys.LAST_FLIGHTLOG_IMPORT_MS] ?: 0L
        )
    }

    suspend fun getSnapshot(): VitalLogSettings = settingsFlow.first()

    suspend fun setThemeMode(mode: AppThemeMode) {
        context.vitalLogDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setUnitSystem(units: UnitSystem) {
        context.vitalLogDataStore.edit { it[Keys.UNIT_SYSTEM] = units.name }
    }

    suspend fun setUserProfile(age: Int, heightCm: Float, sex: BiologicalSex, targetSleepHours: Float) {
        context.vitalLogDataStore.edit {
            it[Keys.USER_AGE] = age.coerceIn(10, 120)
            it[Keys.USER_HEIGHT_CM] = heightCm.coerceIn(90f, 240f)
            it[Keys.BIOLOGICAL_SEX] = sex.name
            it[Keys.TARGET_SLEEP_HOURS] = targetSleepHours.coerceIn(4f, 12f)
        }
    }

    suspend fun setHrvCaptureDuration(sec: Int) {
        context.vitalLogDataStore.edit { it[Keys.HRV_CAPTURE_DURATION_SEC] = sec.coerceIn(30, 300) }
    }

    suspend fun setBreathingPattern(pattern: BreathingPattern) {
        context.vitalLogDataStore.edit { it[Keys.BREATHING_PATTERN] = pattern.name }
    }

    suspend fun setFlagSecure(enabled: Boolean) {
        context.vitalLogDataStore.edit { it[Keys.FLAG_SECURE_ENABLED] = enabled }
    }

    suspend fun setAppLock(enabled: Boolean, pinHash: String? = null) {
        context.vitalLogDataStore.edit {
            it[Keys.APP_LOCK_ENABLED] = enabled
            if (pinHash != null) it[Keys.APP_LOCK_PIN_HASH] = pinHash
            if (!enabled) {
                it[Keys.APP_LOCK_FAILED_ATTEMPTS] = 0
                it[Keys.APP_LOCK_LOCKED_UNTIL_MS] = 0L
            }
        }
    }

    suspend fun setAppLockTimeout(timeoutSec: Int) {
        context.vitalLogDataStore.edit { it[Keys.APP_LOCK_TIMEOUT_SEC] = timeoutSec.coerceIn(0, 1800) }
    }

    suspend fun updatePinLockoutState(failedAttempts: Int, lockedUntilMs: Long) {
        context.vitalLogDataStore.edit {
            it[Keys.APP_LOCK_FAILED_ATTEMPTS] = failedAttempts.coerceAtLeast(0)
            it[Keys.APP_LOCK_LOCKED_UNTIL_MS] = lockedUntilMs.coerceAtLeast(0L)
        }
    }

    suspend fun setIceProfile(
        bloodType: String,
        contactName: String,
        contactPhone: String,
        allergies: String,
        conditions: String,
        organDonor: Boolean
    ) {
        context.vitalLogDataStore.edit {
            it[Keys.BLOOD_TYPE] = bloodType.trim()
            it[Keys.ICE_CONTACT_NAME] = contactName.trim()
            it[Keys.ICE_CONTACT_PHONE] = contactPhone.trim()
            it[Keys.ICE_ALLERGIES_SUMMARY] = allergies.trim()
            it[Keys.ICE_MEDICAL_CONDITIONS] = conditions.trim()
            it[Keys.ICE_ORGAN_DONOR] = organDonor
        }
    }

    suspend fun setHealthConnectAutoSync(enabled: Boolean) {
        context.vitalLogDataStore.edit { it[Keys.HEALTH_CONNECT_AUTO_SYNC] = enabled }
    }

    suspend fun markHealthConnectSynced(nowMs: Long = System.currentTimeMillis()) {
        context.vitalLogDataStore.edit { it[Keys.LAST_HEALTH_CONNECT_SYNC_MS] = nowMs }
    }

    suspend fun markVaultExported(nowMs: Long = System.currentTimeMillis()) {
        context.vitalLogDataStore.edit { it[Keys.LAST_VAULT_EXPORT_MS] = nowMs }
    }

    suspend fun markVektorLogImported(nowMs: Long = System.currentTimeMillis()) {
        context.vitalLogDataStore.edit { it[Keys.LAST_VEKTORLOG_IMPORT_MS] = nowMs }
    }

    suspend fun markFlightLogImported(nowMs: Long = System.currentTimeMillis()) {
        context.vitalLogDataStore.edit { it[Keys.LAST_FLIGHTLOG_IMPORT_MS] = nowMs }
    }

    suspend fun clearFlightLogImportTimestamp() {
        context.vitalLogDataStore.edit { it[Keys.LAST_FLIGHTLOG_IMPORT_MS] = 0L }
    }
}
