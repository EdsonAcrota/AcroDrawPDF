package com.acrodraw.pdf.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface ProjectDao {
    @Query("SELECT * FROM projects WHERE archived = 0 ORDER BY updatedAt DESC")
    fun observeActive(): Flow<List<ProjectEntity>>

    @Upsert
    suspend fun upsert(project: ProjectEntity)

    @Delete
    suspend fun delete(project: ProjectEntity)
}

@Dao
interface DocumentDao {
    @Query("SELECT * FROM documents WHERE projectId = :projectId ORDER BY importedAt DESC")
    fun observeByProject(projectId: String): Flow<List<DocumentEntity>>

    @Upsert
    suspend fun upsert(document: DocumentEntity)
}

@Dao
interface PinDao {
    @Query("SELECT * FROM pins WHERE documentId = :documentId ORDER BY number")
    fun observeByDocument(documentId: String): Flow<List<PinEntity>>

    @Query("SELECT COALESCE(MAX(number), 0) + 1 FROM pins WHERE documentId = :documentId")
    suspend fun nextNumber(documentId: String): Int

    @Upsert
    suspend fun upsert(pin: PinEntity)

    @Delete
    suspend fun delete(pin: PinEntity)
}

@Dao
interface PhotoDao {
    @Query("SELECT * FROM photos WHERE pinId = :pinId ORDER BY sortOrder")
    fun observeByPin(pinId: String): Flow<List<PhotoEntity>>

    @Upsert
    suspend fun upsert(photo: PhotoEntity)

    @Delete
    suspend fun delete(photo: PhotoEntity)
}
