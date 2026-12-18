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
}
