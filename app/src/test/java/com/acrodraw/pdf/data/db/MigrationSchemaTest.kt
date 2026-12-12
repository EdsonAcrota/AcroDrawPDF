package com.acrodraw.pdf.data.db

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Las migraciones 4 → 5 y 5 → 6 se escribieron a mano: aquí se comparan con el SQL que Room
 * exporta para la última versión. Si alguien cambia una de las tablas nuevas sin actualizar la migración, falla.
 */
class MigrationSchemaTest {
    private val schema: String by lazy {
        val file = listOf("schemas", "app/schemas")
            .map { File(it, "com.acrodraw.pdf.data.db.AcroDrawDatabase/6.json") }
            .firstOrNull { it.exists() }
        assertTrue("No se encontró el esquema exportado de la versión 6", file != null)
        file!!.readText()
    }

    private fun tableSql(table: String): String {
        val m = Regex("\"tableName\":\\s*\"$table\",\\s*\"createSql\":\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").find(schema)
        assertTrue("Tabla $table no está en el esquema", m != null)
        return m!!.groupValues[1].replace("\${TABLE_NAME}", table)
    }

    private fun indexSql(table: String, index: String): String {
        val m = Regex("\"name\":\\s*\"$index\"[\\s\\S]*?\"createSql\":\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").find(schema)
        assertTrue("Índice $index no está en el esquema", m != null)
        return m!!.groupValues[1].replace("\${TABLE_NAME}", table).replace("\${INDEX_NAME}", index)
    }

    @Test
    fun migration4to5MatchesRoomSchema() {
        val expected = listOf(
            tableSql("people"),
            indexSql("people", "index_people_projectId"),
            tableSql("pin_events"),
            indexSql("pin_events", "index_pin_events_pinId"),
            tableSql("annotations"),
            indexSql("annotations", "index_annotations_documentId_pageIndex"),
        )
        assertEquals(expected, MIGRATION_4_5_SQL)
    }

    @Test
    fun migration5to6MatchesRoomSchema() {
        val expected = listOf(
            tableSql("attachments"),
            indexSql("attachments", "index_attachments_eventId"),
            indexSql("attachments", "index_attachments_pinId"),
        )
        assertEquals(expected, MIGRATION_5_6_SQL)
    }
}
