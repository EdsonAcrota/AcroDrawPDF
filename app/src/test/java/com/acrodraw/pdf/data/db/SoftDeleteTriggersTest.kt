package com.acrodraw.pdf.data.db

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.sql.Connection
import java.sql.DriverManager

/**
 * Prueba los triggers de borrado lógico sobre un SQLite real (sqlite-jdbc) con las tablas
 * exactamente como las define Room en la versión 7.
 */
class SoftDeleteTriggersTest {
    private lateinit var db: Connection

    private val schema: String by lazy {
        listOf("schemas", "app/schemas")
            .map { File(it, "com.acrodraw.pdf.data.db.AcroDrawDatabase/7.json") }
            .first { it.exists() }
            .readText()
    }

    @Before
    fun setUp() {
        db = DriverManager.getConnection("jdbc:sqlite::memory:")
        exec("PRAGMA foreign_keys = ON")
        // Como en Android: SQLite del sistema trae los triggers recursivos activados.
        exec("PRAGMA recursive_triggers = ON")
        SyncSchema.TABLES.forEach { t ->
            val m = Regex("\"tableName\":\\s*\"$t\",\\s*\"createSql\":\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").find(schema)!!
            exec(m.groupValues[1].replace("\${TABLE_NAME}", t).replace("\\\"", "\""))
        }
        SyncSchema.SUPPORT_SQL.forEach { exec(it) }
        // Un proyecto con un plano, un pin con foto e historial con adjunto; todo ya sincronizado (dirty = 0).
        exec("INSERT INTO projects (id, name, client, description, createdAt, updatedAt, archived, deletedAt, dirty) VALUES ('p', 'P', '', '', 1, 1, 0, NULL, 0)")
        exec(
            "INSERT INTO documents (id, projectId, name, filePath, sha256, pageCount, revision, importedAt, firstPage, specialtyId, updatedAt, deletedAt, dirty) " +
                "VALUES ('d', 'p', 'D', '/x.pdf', 'h', 1, '', 1, 0, NULL, 1, NULL, 0)",
        )
        exec(
            "INSERT INTO pins (id, documentId, pageIndex, x, y, number, title, note, categoryId, status, priority, assignee, dueDate, createdAt, updatedAt, isRfi, rfiNumber, answer, answeredBy, answeredAt, deletedAt, dirty) " +
                "VALUES ('pin', 'd', 0, 0.5, 0.5, 1, '', '', NULL, 'OPEN', 'MEDIUM', '', NULL, 1, 1, 0, NULL, NULL, NULL, NULL, NULL, 0)",
        )
        exec(
            "INSERT INTO photos (id, pinId, filePath, thumbnailPath, caption, takenAt, width, height, sortOrder, updatedAt, deletedAt, dirty) " +
                "VALUES ('ph', 'pin', '/a.jpg', '/a_t.jpg', '', 1, 10, 10, 0, 1, NULL, 0)",
        )
        exec("INSERT INTO pin_events (id, pinId, type, text, author, status, createdAt, updatedAt, deletedAt, dirty) VALUES ('ev', 'pin', 'COMMENT', '', '', NULL, 1, 1, NULL, 0)")
        exec(
            "INSERT INTO attachments (id, eventId, pinId, isPhoto, name, mime, filePath, thumbnailPath, width, height, sizeBytes, createdAt, updatedAt, deletedAt, dirty) " +
                "VALUES ('at', 'ev', 'pin', 0, 'a.pdf', 'application/pdf', '/b.pdf', NULL, 0, 0, 1, 1, 1, NULL, 0)",
        )
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun localUpdateMarksRowDirtyAndStampsTime() {
        exec("UPDATE pins SET title = 'nuevo' WHERE id = 'pin'")
        assertEquals(1L, long("SELECT dirty FROM pins WHERE id = 'pin'"))
        assertTrue(long("SELECT updatedAt FROM pins WHERE id = 'pin'")!! > 1_600_000_000_000L)
        assertEquals(0L, long("SELECT dirty FROM documents WHERE id = 'd'"))
    }

    @Test
    fun updatesDoNotRecurseWithRecursiveTriggersOn() {
        exec("UPDATE projects SET updatedAt = 7 WHERE id = 'p'") // «tocar» el proyecto
        assertEquals(1L, long("SELECT dirty FROM projects WHERE id = 'p'"))
        exec("UPDATE projects SET deletedAt = 9 WHERE id = 'p'") // borrar en cascada
        assertEquals(9L, long("SELECT deletedAt FROM attachments WHERE id = 'at'"))
        exec("UPDATE projects SET name = 'Q' WHERE id = 'p'")
        exec("UPDATE pins SET title = 'x' WHERE id = 'pin'")
        assertEquals(1L, long("SELECT dirty FROM pins WHERE id = 'pin'"))
    }

    @Test
    fun deletingDocumentHidesEverythingBelowWithSameTime() {
        exec("UPDATE documents SET deletedAt = 5000 WHERE id = 'd'")
        listOf("pins" to "pin", "photos" to "ph", "pin_events" to "ev", "attachments" to "at").forEach { (t, id) ->
            assertEquals("$t borrado", 5000L, long("SELECT deletedAt FROM $t WHERE id = '$id'"))
            assertEquals("$t pendiente de subir", 1L, long("SELECT dirty FROM $t WHERE id = '$id'"))
        }
        assertNull(long("SELECT deletedAt FROM projects WHERE id = 'p'"))
    }

    @Test
    fun restoringBringsBackOnlyWhatWasDeletedTogether() {
        exec("UPDATE photos SET deletedAt = 1000 WHERE id = 'ph'") // borrada antes, por separado
        exec("UPDATE pins SET deletedAt = 2000 WHERE id = 'pin'")
        exec("UPDATE pins SET deletedAt = NULL WHERE id = 'pin'")
        assertNull(long("SELECT deletedAt FROM pin_events WHERE id = 'ev'"))
        assertNull(long("SELECT deletedAt FROM attachments WHERE id = 'at'"))
        assertEquals(1000L, long("SELECT deletedAt FROM photos WHERE id = 'ph'"))
    }

    @Test
    fun deletingProjectReachesTheWholeTree() {
        exec("UPDATE projects SET deletedAt = 7000 WHERE id = 'p'")
        assertEquals(7000L, long("SELECT deletedAt FROM attachments WHERE id = 'at'"))
    }

    @Test
    fun serverWritesDoNotTriggerAnything() {
        exec("UPDATE sync_ctl SET applying = 1")
        exec("UPDATE documents SET deletedAt = 9000, updatedAt = 8000, dirty = 0 WHERE id = 'd'")
        assertEquals(0L, long("SELECT dirty FROM documents WHERE id = 'd'"))
        assertEquals(8000L, long("SELECT updatedAt FROM documents WHERE id = 'd'"))
        assertNull(long("SELECT deletedAt FROM pins WHERE id = 'pin'"))
    }

    private fun exec(sql: String) {
        db.createStatement().use { it.execute(sql) }
    }

    private fun long(sql: String): Long? = db.createStatement().use { st ->
        st.executeQuery(sql).use { rs -> if (rs.next()) rs.getLong(1).takeUnless { rs.wasNull() } else null }
    }
}
