package com.acrodraw.pdf.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ProjectEntity::class,
        SpecialtyEntity::class,
        DocumentEntity::class,
        PageEntity::class,
        CategoryEntity::class,
        PinEntity::class,
        PhotoEntity::class,
        CustomFieldEntity::class,
        CustomFieldValueEntity::class,
        PageScaleEntity::class,
        MeasurementEntity::class,
        PersonEntity::class,
        PinEventEntity::class,
        AnnotationEntity::class,
        AttachmentEntity::class,
    ],
    version = 7,
    exportSchema = true,
)
abstract class AcroDrawDatabase : RoomDatabase() {
    abstract fun projectDao(): ProjectDao
    abstract fun documentDao(): DocumentDao
    abstract fun pageDao(): PageDao
    abstract fun specialtyDao(): SpecialtyDao
    abstract fun pinDao(): PinDao
    abstract fun photoDao(): PhotoDao
    abstract fun customFieldDao(): CustomFieldDao
    abstract fun measureDao(): MeasureDao
    abstract fun exportDao(): ExportDao
    abstract fun personDao(): PersonDao
    abstract fun pinEventDao(): PinEventDao
    abstract fun annotationDao(): AnnotationDao
    abstract fun attachmentDao(): AttachmentDao
    abstract fun trashDao(): TrashDao
}

/** v1 → v2: especialidades y hoja de origen del plano. Conserva los datos existentes. */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `specialties` (`id` TEXT NOT NULL, `projectId` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                "`colorArgb` INTEGER NOT NULL, `sortOrder` INTEGER NOT NULL, PRIMARY KEY(`id`), " +
                "FOREIGN KEY(`projectId`) REFERENCES `projects`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_specialties_projectId` ON `specialties` (`projectId`)")
        db.execSQL("ALTER TABLE `documents` ADD COLUMN `firstPage` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE `documents` ADD COLUMN `specialtyId` TEXT")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_documents_specialtyId` ON `documents` (`specialtyId`)")
        // Especialidades por defecto para los proyectos que ya existían.
        DEFAULT_SPECIALTIES.forEachIndexed { i, (name, color) ->
            db.execSQL(
                "INSERT INTO specialties (id, projectId, name, colorArgb, sortOrder) " +
                    "SELECT lower(hex(randomblob(16))), id, ?, ?, ? FROM projects",
                arrayOf<Any>(name, color, i),
            )
        }
    }
}

/** v2 → v3: subcarpetas dentro de cada especialidad. */
val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `pins` ADD COLUMN `isRfi` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE `pins` ADD COLUMN `rfiNumber` INTEGER")
        db.execSQL("ALTER TABLE `pins` ADD COLUMN `answer` TEXT")
        db.execSQL("ALTER TABLE `pins` ADD COLUMN `answeredBy` TEXT")
        db.execSQL("ALTER TABLE `pins` ADD COLUMN `answeredAt` INTEGER")
    }
}

val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `specialties` ADD COLUMN `parentId` TEXT")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_specialties_parentId` ON `specialties` (`parentId`)")
    }
}

/**
 * v4 → v5: catálogo de responsables, historial de cada pin y anotaciones sobre el plano.
 * El SQL es el mismo que genera Room; un test lo compara con el esquema exportado.
 */
val MIGRATION_4_5_SQL = listOf(
    "CREATE TABLE IF NOT EXISTS `people` (`id` TEXT NOT NULL, `projectId` TEXT NOT NULL, `name` TEXT NOT NULL, `company` TEXT NOT NULL, " +
        "`role` TEXT NOT NULL, `specialtyId` TEXT, `email` TEXT NOT NULL, `phone` TEXT NOT NULL, PRIMARY KEY(`id`), " +
        "FOREIGN KEY(`projectId`) REFERENCES `projects`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
    "CREATE INDEX IF NOT EXISTS `index_people_projectId` ON `people` (`projectId`)",
    "CREATE TABLE IF NOT EXISTS `pin_events` (`id` TEXT NOT NULL, `pinId` TEXT NOT NULL, `type` TEXT NOT NULL, `text` TEXT NOT NULL, " +
        "`author` TEXT NOT NULL, `status` TEXT, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`id`), " +
        "FOREIGN KEY(`pinId`) REFERENCES `pins`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
    "CREATE INDEX IF NOT EXISTS `index_pin_events_pinId` ON `pin_events` (`pinId`)",
    "CREATE TABLE IF NOT EXISTS `annotations` (`id` TEXT NOT NULL, `documentId` TEXT NOT NULL, `pageIndex` INTEGER NOT NULL, " +
        "`type` TEXT NOT NULL, `points` TEXT NOT NULL, `text` TEXT NOT NULL, `colorArgb` INTEGER NOT NULL, `weight` REAL NOT NULL, " +
        "`createdAt` INTEGER NOT NULL, PRIMARY KEY(`id`), " +
        "FOREIGN KEY(`documentId`) REFERENCES `documents`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
    "CREATE INDEX IF NOT EXISTS `index_annotations_documentId_pageIndex` ON `annotations` (`documentId`, `pageIndex`)",
)

val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        MIGRATION_4_5_SQL.forEach { db.execSQL(it) }
    }
}

/** v5 → v6: fotos y archivos adjuntos a las subsanaciones y comentarios. */
val MIGRATION_5_6_SQL = listOf(
    "CREATE TABLE IF NOT EXISTS `attachments` (`id` TEXT NOT NULL, `eventId` TEXT NOT NULL, `pinId` TEXT NOT NULL, `isPhoto` INTEGER NOT NULL, " +
        "`name` TEXT NOT NULL, `mime` TEXT NOT NULL, `filePath` TEXT NOT NULL, `thumbnailPath` TEXT, `width` INTEGER NOT NULL, " +
        "`height` INTEGER NOT NULL, `sizeBytes` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`id`), " +
        "FOREIGN KEY(`eventId`) REFERENCES `pin_events`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
    "CREATE INDEX IF NOT EXISTS `index_attachments_eventId` ON `attachments` (`eventId`)",
    "CREATE INDEX IF NOT EXISTS `index_attachments_pinId` ON `attachments` (`pinId`)",
)

val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        MIGRATION_5_6_SQL.forEach { db.execSQL(it) }
    }
}
