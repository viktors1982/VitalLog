package com.vitallog.health.service

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.vitallog.health.VitalLogApp
import com.vitallog.health.widget.VitalLogGlanceWidget
import java.util.concurrent.TimeUnit

/**
 * 100% Local On-Device Background Sync Worker (zero network constraints, 0 INTERNET).
 * Periodically syncs Android Health Connect local records and refreshes the Glance Home Widget.
 */
class HealthSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? VitalLogApp ?: return Result.success()
        val settings = app.container.settingsRepository.getSnapshot()
        if (settings.healthConnectAutoSync) {
            runCatching { app.container.repository.syncHealthConnect(lookbackDays = 7L) }
        }
        runCatching { VitalLogGlanceWidget.refreshAll(applicationContext) }
        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "vitallog_local_health_sync"

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<HealthSyncWorker>(6, TimeUnit.HOURS).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }
    }
}
