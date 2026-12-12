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
    ],
    version = 4,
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
