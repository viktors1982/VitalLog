package com.vitallog.health.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        HrvSessionEntity::class,
        VitalMeasurementEntity::class,
        SleepLogEntity::class,
        ExternalLoadEntity::class,
        MedicationEntity::class,
        MedicationDoseLogEntity::class,
        LabResultEntity::class,
        MedicalVaultItemEntity::class,
        FlightExposureEntity::class
    ],
    version = 2,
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
    abstract fun flightExposureDao(): FlightExposureDao

    companion object {
        private const val DB_NAME = "vitallog_medical.db"

        internal val MIGRATION_1_2_STATEMENTS = listOf(
            """
            CREATE TABLE IF NOT EXISTS `flight_exposures` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `flightKey` TEXT NOT NULL,
                `startTimeMs` INTEGER NOT NULL,
                `endTimeMs` INTEGER NOT NULL,
                `originIata` TEXT NOT NULL,
                `destIata` TEXT NOT NULL,
                `aircraftCode` TEXT NOT NULL,
                `distanceFlownM` REAL NOT NULL,
                `maxCabinAltitudeM` REAL NOT NULL,
                `minCabinPressureHpa` REAL NOT NULL,
                `cosmicDoseMicroSv` REAL NOT NULL,
                `timezoneDeltaHours` REAL NOT NULL,
                `maxTurbulenceG` REAL NOT NULL,
                `source` TEXT NOT NULL,
                `importedAtMs` INTEGER NOT NULL
            )
            """.trimIndent(),
            "CREATE INDEX IF NOT EXISTS `index_flight_exposures_endTimeMs` ON `flight_exposures` (`endTimeMs`)",
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_flight_exposures_flightKey` ON `flight_exposures` (`flightKey`)"
        )

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                for (sql in MIGRATION_1_2_STATEMENTS) {
                    db.execSQL(sql)
                }
            }
        }

        fun create(context: Context): VitalLogDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                VitalLogDatabase::class.java,
                DB_NAME
            )
                .addMigrations(MIGRATION_1_2)
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                .build()
    }
}
