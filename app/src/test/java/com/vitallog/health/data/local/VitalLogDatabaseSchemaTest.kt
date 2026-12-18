package com.vitallog.health.data.local

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.sql.DriverManager

/**
 * Verifies the KSP-exported Room SQLite schema (v1) executes cleanly inside real SQLite
 * with PRAGMA foreign_keys = ON and all 8 tables & indices present.
 */
class VitalLogDatabaseSchemaTest {

    @Test
    fun `exported Room schema v1 executes cleanly in SQLite with foreign key enforcement`() {
        val candidates = listOf(
            File("schemas/com.vitallog.health.data.local.VitalLogDatabase/1.json"),
            File("app/schemas/com.vitallog.health.data.local.VitalLogDatabase/1.json")
        )
        val schemaFile = candidates.firstOrNull { it.exists() }
        assertTrue("Room schema 1.json must be exported by KSP", schemaFile != null && schemaFile.exists())

        val root = JSONObject(schemaFile!!.readText())
        val dbObj = root.getJSONObject("database")
        assertEquals(1, dbObj.getInt("version"))
        val entities = dbObj.getJSONArray("entities")
        assertEquals(8, entities.length())

        DriverManager.getConnection("jdbc:sqlite::memory:").use { conn ->
            conn.createStatement().use { stmt ->
                stmt.execute("PRAGMA foreign_keys = ON;")
                for (i in 0 until entities.length()) {
                    val entity = entities.getJSONObject(i)
                    val tableName = entity.getString("tableName")
                    val createSql = entity.getString("createSql").replace("\${TABLE_NAME}", tableName)
                    stmt.execute(createSql)
                    val indices = entity.optJSONArray("indices")
                    if (indices != null) {
                        for (j in 0 until indices.length()) {
                            val idxSql = indices.getJSONObject(j)
                                .getString("createSql")
                                .replace("\${TABLE_NAME}", tableName)
                            stmt.execute(idxSql)
                        }
                    }
                }
                // Verify foreign key cascade on medication_dose_logs -> medications
                stmt.execute("INSERT INTO medications(id, name, dosage, scheduleText, active, prescribedBy, notes, createdAtMs) VALUES (1, 'Mg', '300mg', '21:00', 1, '', '', 1000);")
                stmt.execute("INSERT INTO medication_dose_logs(medicationId, takenAtMs, skipped, note) VALUES (1, 2000, 0, '');")
                stmt.execute("DELETE FROM medications WHERE id = 1;")
                val rs = stmt.executeQuery("SELECT COUNT(*) FROM medication_dose_logs;")
                assertTrue(rs.next())
                assertEquals(0, rs.getInt(1))
            }
        }
    }

    @Test
    fun `exported Room schema v2 and incremental MIGRATION_1_2 preserve v1 data and add flight_exposures cleanly`() {
        val schema1 = listOf(
            File("schemas/com.vitallog.health.data.local.VitalLogDatabase/1.json"),
            File("app/schemas/com.vitallog.health.data.local.VitalLogDatabase/1.json")
        ).firstOrNull { it.exists() }
        val schema2 = listOf(
            File("schemas/com.vitallog.health.data.local.VitalLogDatabase/2.json"),
            File("app/schemas/com.vitallog.health.data.local.VitalLogDatabase/2.json")
        ).firstOrNull { it.exists() }
        assertTrue("Room schema 1.json must exist", schema1 != null && schema1.exists())
        assertTrue("Room schema 2.json must be exported by KSP", schema2 != null && schema2.exists())

        val dbObj2 = JSONObject(schema2!!.readText()).getJSONObject("database")
        assertEquals(2, dbObj2.getInt("version"))
        val entities2 = dbObj2.getJSONArray("entities")
        assertEquals(9, entities2.length())

        // 1. Fresh v2 schema executes cleanly in real SQLite
        val freshColumns = HashSet<String>()
        DriverManager.getConnection("jdbc:sqlite::memory:").use { conn ->
            conn.createStatement().use { stmt ->
                stmt.execute("PRAGMA foreign_keys = ON;")
                for (i in 0 until entities2.length()) {
                    val entity = entities2.getJSONObject(i)
                    val tableName = entity.getString("tableName")
                    stmt.execute(entity.getString("createSql").replace("\${TABLE_NAME}", tableName))
                    val indices = entity.optJSONArray("indices")
                    if (indices != null) {
                        for (j in 0 until indices.length()) {
                            stmt.execute(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", tableName))
                        }
                    }
                }
                val rs = stmt.executeQuery("PRAGMA table_info(flight_exposures);")
                while (rs.next()) {
                    freshColumns.add("${rs.getString("name")}:${rs.getString("type")}:${rs.getInt("notnull")}")
                }
            }
        }
        assertTrue("flight_exposures table must be present in v2 schema", freshColumns.isNotEmpty())

        // 2. Migrate a live v1 SQLite DB with existing user data via MIGRATION_1_2_STATEMENTS
        val dbObj1 = JSONObject(schema1!!.readText()).getJSONObject("database")
        val entities1 = dbObj1.getJSONArray("entities")
        DriverManager.getConnection("jdbc:sqlite::memory:").use { conn ->
            conn.createStatement().use { stmt ->
                stmt.execute("PRAGMA foreign_keys = ON;")
                for (i in 0 until entities1.length()) {
                    val entity = entities1.getJSONObject(i)
                    val tableName = entity.getString("tableName")
                    stmt.execute(entity.getString("createSql").replace("\${TABLE_NAME}", tableName))
                    val indices = entity.optJSONArray("indices")
                    if (indices != null) {
                        for (j in 0 until indices.length()) {
                            stmt.execute(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", tableName))
                        }
                    }
                }
                // Insert existing v1 user data
                stmt.execute("INSERT INTO medications(id, name, dosage, scheduleText, active, prescribedBy, notes, createdAtMs) VALUES (7, 'Vit D3', '2000 IU', '08:00', 1, '', '', 1000);")

                // Apply exact production MIGRATION_1_2 statements
                for (sql in VitalLogDatabase.MIGRATION_1_2_STATEMENTS) {
                    stmt.execute(sql)
                }

                // Existing v1 row must survive migration intact
                val medRs = stmt.executeQuery("SELECT name FROM medications WHERE id = 7;")
                assertTrue(medRs.next())
                assertEquals("Vit D3", medRs.getString(1))

                // Migrated flight_exposures columns must match KSP-exported v2 schema identically
                val migratedColumns = HashSet<String>()
                val colRs = stmt.executeQuery("PRAGMA table_info(flight_exposures);")
                while (colRs.next()) {
                    migratedColumns.add("${colRs.getString("name")}:${colRs.getString("type")}:${colRs.getInt("notnull")}")
                }
                assertEquals("MIGRATION_1_2 columns must match KSP v2 schema exactly", freshColumns, migratedColumns)

                // Verify indices & unique flightKey upsert behavior
                stmt.execute(
                    "INSERT OR REPLACE INTO flight_exposures(flightKey, startTimeMs, endTimeMs, originIata, destIata, aircraftCode, distanceFlownM, maxCabinAltitudeM, minCabinPressureHpa, cosmicDoseMicroSv, timezoneDeltaHours, maxTurbulenceG, source, importedAtMs) " +
                        "VALUES ('FL_1_RIX_NRT', 1000, 2000, 'RIX', 'NRT', 'A359', 8340000.0, 1890.0, 806.0, 68.2, 7.0, 1.36, 'FLIGHTLOG_IMPORT', 3000);"
                )
                stmt.execute(
                    "INSERT OR REPLACE INTO flight_exposures(flightKey, startTimeMs, endTimeMs, originIata, destIata, aircraftCode, distanceFlownM, maxCabinAltitudeM, minCabinPressureHpa, cosmicDoseMicroSv, timezoneDeltaHours, maxTurbulenceG, source, importedAtMs) " +
                        "VALUES ('FL_1_RIX_NRT', 1000, 2000, 'RIX', 'NRT', 'A359', 8340000.0, 1890.0, 806.0, 70.0, 7.0, 1.36, 'FLIGHTLOG_IMPORT', 4000);"
                )
                val countRs = stmt.executeQuery("SELECT COUNT(*), cosmicDoseMicroSv FROM flight_exposures;")
                assertTrue(countRs.next())
                assertEquals(1, countRs.getInt(1))
                assertEquals(70.0, countRs.getDouble(2), 0.01)
            }
        }
    }
}
