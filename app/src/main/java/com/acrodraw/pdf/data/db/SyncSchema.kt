package com.acrodraw.pdf.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Preparación para sincronizar con la nube (fase 5).
 *
 * Cada tabla lleva `updatedAt`, `deletedAt` (borrado lógico) y `dirty` (cambios sin subir).
 * Unos triggers de SQLite se encargan de dos cosas para que ningún código las olvide:
 *  - Sellar: cualquier UPDATE local pone `updatedAt` = ahora y `dirty` = 1.
 *  - Cascada: al borrar (o restaurar) una fila, sus hijas se borran (o restauran) con la misma marca de tiempo.
 * Mientras la sincronización escribe datos que vienen del servidor pone `sync_ctl.applying` = 1 y los triggers no actúan.
 */
object SyncSchema {
    /** Todas las tablas de Room. */
    val TABLES = listOf(
        "projects", "specialties", "documents", "pages", "categories", "pins", "photos",
        "custom_fields", "custom_field_values", "page_scales", "measurements",
        "people", "pin_events", "annotations", "attachments",
    )

    /** Tablas que ya tenían `updatedAt` antes de la versión 7. */
    private val HAD_UPDATED_AT = setOf("projects", "pins")

    /** Columna con la fecha de creación, para dar un `updatedAt` razonable a las filas existentes. */
    private val CREATED_COLUMN = mapOf(
        "documents" to "importedAt",
        "photos" to "takenAt",
        "measurements" to "createdAt",
        "pin_events" to "createdAt",
        "annotations" to "createdAt",
        "attachments" to "createdAt",
    )

    /** Padre → hijas (tabla, columna que apunta al padre). Igual que las claves foráneas con ON DELETE CASCADE. */
    val CASCADES: Map<String, List<Pair<String, String>>> = mapOf(
        "projects" to listOf(
            "specialties" to "projectId",
            "documents" to "projectId",
            "categories" to "projectId",
            "custom_fields" to "projectId",
            "people" to "projectId",
        ),
        "documents" to listOf(
            "pages" to "documentId",
            "pins" to "documentId",
            "page_scales" to "documentId",
            "measurements" to "documentId",
            "annotations" to "documentId",
        ),
        "pins" to listOf(
            "photos" to "pinId",
            "custom_field_values" to "pinId",
            "pin_events" to "pinId",
        ),
        "custom_fields" to listOf("custom_field_values" to "fieldId"),
        "pin_events" to listOf("attachments" to "eventId"),
    )

    /** Milisegundos desde 1970, como System.currentTimeMillis(). */
    private const val NOW_MS = "CAST((julianday('now') - 2440587.5) * 86400000 AS INTEGER)"

    private const val NOT_APPLYING = "(SELECT applying FROM sync_ctl WHERE id = 0) = 0"

    /** v6 → v7: columnas de sincronización en todas las tablas. */
    val MIGRATION_6_7_SQL: List<String> = TABLES.flatMap { t ->
        buildList {
            if (t !in HAD_UPDATED_AT) add("ALTER TABLE `$t` ADD COLUMN `updatedAt` INTEGER NOT NULL DEFAULT 0")
            add("ALTER TABLE `$t` ADD COLUMN `deletedAt` INTEGER")
            add("ALTER TABLE `$t` ADD COLUMN `dirty` INTEGER NOT NULL DEFAULT 1")
        }
    }

    /** Fechas iniciales para las filas que ya existían. */
    val MIGRATION_6_7_BACKFILL: List<String> = TABLES.filter { it !in HAD_UPDATED_AT }.map { t ->
        val created = CREATED_COLUMN[t]
        "UPDATE `$t` SET updatedAt = " + (if (created != null) "`$created`" else NOW_MS)
    }

    /** Tabla de control y triggers. Se ejecuta en cada apertura (todo es IF NOT EXISTS). */
    val SUPPORT_SQL: List<String> = buildList {
        add("CREATE TABLE IF NOT EXISTS sync_ctl (id INTEGER PRIMARY KEY CHECK (id = 0), applying INTEGER NOT NULL)")
        add("INSERT OR IGNORE INTO sync_ctl (id, applying) VALUES (0, 0)")
        // Archivos ya subidos a la nube (ruta relativa a la carpeta privada y su tamaño).
        add("CREATE TABLE IF NOT EXISTS file_sync (rel TEXT PRIMARY KEY, size INTEGER NOT NULL, uploadedAt INTEGER NOT NULL)")
        // Si la app se cerró a mitad de una sincronización, la marca no debe quedar encendida.
        add("UPDATE sync_ctl SET applying = 0")
        // Android compila SQLite con triggers recursivos activados: el UPDATE del propio trigger lo
        // volvería a disparar sin fin. Solo se sella si el cambio no trae ya su sello (updatedAt
        // nuevo y dirty = 1), y el sello siempre avanza al menos 1 ms para que la condición corte.
        TABLES.forEach { t ->
            add("DROP TRIGGER IF EXISTS stamp_$t")
            add(
                "CREATE TRIGGER stamp_$t AFTER UPDATE ON `$t` FOR EACH ROW " +
                    "WHEN $NOT_APPLYING AND (NEW.updatedAt = OLD.updatedAt OR NEW.dirty = 0) " +
                    "BEGIN UPDATE `$t` SET updatedAt = MAX($NOW_MS, NEW.updatedAt + 1), dirty = 1 WHERE rowid = NEW.rowid; END",
            )
        }
        CASCADES.forEach { (parent, children) ->
            val del = children.joinToString(" ") { (child, col) ->
                "UPDATE `$child` SET deletedAt = NEW.deletedAt WHERE `$col` = NEW.id AND deletedAt IS NULL;"
            }
            add(
                "CREATE TRIGGER IF NOT EXISTS softdelete_$parent AFTER UPDATE OF deletedAt ON `$parent` FOR EACH ROW " +
                    "WHEN OLD.deletedAt IS NULL AND NEW.deletedAt IS NOT NULL AND $NOT_APPLYING BEGIN $del END",
            )
            // Al restaurar vuelven solo las hijas que se borraron junto con el padre (misma marca de tiempo).
            val restore = children.joinToString(" ") { (child, col) ->
                "UPDATE `$child` SET deletedAt = NULL WHERE `$col` = NEW.id AND deletedAt = OLD.deletedAt;"
            }
            add(
                "CREATE TRIGGER IF NOT EXISTS restore_$parent AFTER UPDATE OF deletedAt ON `$parent` FOR EACH ROW " +
                    "WHEN OLD.deletedAt IS NOT NULL AND NEW.deletedAt IS NULL AND $NOT_APPLYING BEGIN $restore END",
            )
        }
    }

    fun installSupport(db: SupportSQLiteDatabase) {
        SUPPORT_SQL.forEach { db.execSQL(it) }
    }
}

val MIGRATION_6_7 = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        SyncSchema.MIGRATION_6_7_SQL.forEach { db.execSQL(it) }
        SyncSchema.MIGRATION_6_7_BACKFILL.forEach { db.execSQL(it) }
    }
}
