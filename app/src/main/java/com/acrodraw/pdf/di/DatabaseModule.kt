package com.acrodraw.pdf.di

import android.content.Context
import androidx.room.Room
import com.acrodraw.pdf.data.db.AcroDrawDatabase
import com.acrodraw.pdf.data.db.MIGRATION_1_2
import com.acrodraw.pdf.data.db.MIGRATION_2_3
import com.acrodraw.pdf.data.db.MIGRATION_3_4
import com.acrodraw.pdf.data.db.MIGRATION_4_5
import com.acrodraw.pdf.data.db.MIGRATION_5_6
import com.acrodraw.pdf.data.db.MIGRATION_6_7
import com.acrodraw.pdf.data.db.SyncSchema
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    @Provides
    @Singleton
    fun database(@ApplicationContext context: Context): AcroDrawDatabase =
        Room.databaseBuilder(context, AcroDrawDatabase::class.java, "acrodraw.db")
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
            .addCallback(
                object : RoomDatabase.Callback() {
                    // Triggers de borrado lógico y de cambios pendientes; se crean si faltan en cada apertura.
                    override fun onOpen(db: SupportSQLiteDatabase) = SyncSchema.installSupport(db)
                },
            )
            .build()

    @Provides fun projectDao(db: AcroDrawDatabase) = db.projectDao()
    @Provides fun documentDao(db: AcroDrawDatabase) = db.documentDao()
    @Provides fun pageDao(db: AcroDrawDatabase) = db.pageDao()
    @Provides fun specialtyDao(db: AcroDrawDatabase) = db.specialtyDao()
    @Provides fun pinDao(db: AcroDrawDatabase) = db.pinDao()
    @Provides fun photoDao(db: AcroDrawDatabase) = db.photoDao()
    @Provides fun customFieldDao(db: AcroDrawDatabase) = db.customFieldDao()
    @Provides fun measureDao(db: AcroDrawDatabase) = db.measureDao()
    @Provides fun exportDao(db: AcroDrawDatabase) = db.exportDao()
    @Provides fun personDao(db: AcroDrawDatabase) = db.personDao()
    @Provides fun pinEventDao(db: AcroDrawDatabase) = db.pinEventDao()
    @Provides fun annotationDao(db: AcroDrawDatabase) = db.annotationDao()
    @Provides fun attachmentDao(db: AcroDrawDatabase) = db.attachmentDao()
    @Provides fun trashDao(db: AcroDrawDatabase) = db.trashDao()
}
