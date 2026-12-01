package com.acrodraw.pdf.data.db

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        ProjectEntity::class,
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
    version = 1,
    exportSchema = true,
)
abstract class AcroDrawDatabase : RoomDatabase() {
    abstract fun projectDao(): ProjectDao
    abstract fun documentDao(): DocumentDao
    abstract fun pageDao(): PageDao
    abstract fun pinDao(): PinDao
    abstract fun photoDao(): PhotoDao
}
