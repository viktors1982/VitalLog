package com.vitallog.health.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

@Database(
    entities = [
        HrvSessionEntity::class,
        VitalMeasurementEntity::class,
        SleepLogEntity::class,
        ExternalLoadEntity::class,
        MedicationEntity::class,
        MedicationDoseLogEntity::class,
        LabResultEntity::class,
        MedicalVaultItemEntity::class
    ],
    version = 1,
    exportSchema = true
)
@TypeConverters(Converters::class)
abstract class VitalLogDatabase : RoomDatabase() {
    abstract fun hrvSessionDao(): HrvSessionDao
    abstract fun vitalMeasurementDao(): VitalMeasurementDao
    abstract fun sleepLogDao(): SleepLogDao
    abstract fun externalLoadDao(): ExternalLoadDao
    abstract fun medicationDao(): MedicationDao
    abstract fun labResultDao(): LabResultDao
    abstract fun medicalVaultDao(): MedicalVaultDao

    companion object {
        private const val DB_NAME = "vitallog_medical.db"

        fun create(context: Context): VitalLogDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                VitalLogDatabase::class.java,
                DB_NAME
            )
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                .build()
    }
}
