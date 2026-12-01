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

    @Query("SELECT * FROM projects WHERE id = :id")
    fun observe(id: String): Flow<ProjectEntity?>

    @Query("UPDATE projects SET updatedAt = :time WHERE id = :id")
    suspend fun touch(id: String, time: Long = System.currentTimeMillis())

    @Upsert
    suspend fun upsert(project: ProjectEntity)

    @Delete
    suspend fun delete(project: ProjectEntity)
}

/** Conteo de pines por estado para un dueño (proyecto o documento). */
data class StatusCount(val ownerId: String, val status: PinStatus, val n: Int)

data class DocCount(val projectId: String, val n: Int)

@Dao
interface DocumentDao {
    @Query("SELECT * FROM documents WHERE projectId = :projectId ORDER BY importedAt DESC")
    fun observeByProject(projectId: String): Flow<List<DocumentEntity>>

    @Query("SELECT * FROM documents WHERE id = :id")
    fun observe(id: String): Flow<DocumentEntity?>

    @Query("SELECT * FROM documents WHERE id = :id")
    suspend fun get(id: String): DocumentEntity?

    @Query("SELECT * FROM documents WHERE projectId = :projectId AND sha256 = :sha LIMIT 1")
    suspend fun findBySha(projectId: String, sha: String): DocumentEntity?

    @Query("SELECT projectId, COUNT(*) AS n FROM documents GROUP BY projectId")
    fun observeCountsByProject(): Flow<List<DocCount>>

    /** Primer documento de cada proyecto, para la miniatura de la tarjeta. */
    @Query("SELECT * FROM documents d WHERE importedAt = (SELECT MIN(importedAt) FROM documents WHERE projectId = d.projectId)")
    fun observeFirstDocuments(): Flow<List<DocumentEntity>>

    @Upsert
    suspend fun upsert(document: DocumentEntity)

    @Upsert
    suspend fun upsertAll(documents: List<DocumentEntity>)

    @Query("UPDATE documents SET name = :name WHERE id = :id")
    suspend fun rename(id: String, name: String)

    @Query("UPDATE documents SET specialtyId = :specialtyId WHERE id = :id")
    suspend fun setSpecialty(id: String, specialtyId: String?)

    /** Pasa los planos de una carpeta a otra (null = sin carpeta). */
    @Query("UPDATE documents SET specialtyId = :to WHERE specialtyId = :from")
    suspend fun moveFolderContents(from: String, to: String?)

    @Query("SELECT COUNT(*) FROM documents WHERE filePath = :filePath")
    suspend fun countUsingFile(filePath: String): Int

    @Delete
    suspend fun delete(document: DocumentEntity)
}

@Dao
interface SpecialtyDao {
    @Query("SELECT * FROM specialties WHERE projectId = :projectId ORDER BY sortOrder, name")
    fun observeByProject(projectId: String): Flow<List<SpecialtyEntity>>

    @Query("SELECT COALESCE(MAX(sortOrder), -1) + 1 FROM specialties WHERE projectId = :projectId")
    suspend fun nextOrder(projectId: String): Int

    /** Sube las subcarpetas de una carpeta a otra (null = primer nivel). */
    @Query("UPDATE specialties SET parentId = :to WHERE parentId = :from")
    suspend fun reparentChildren(from: String, to: String?)

    @Upsert
    suspend fun upsert(specialty: SpecialtyEntity)

    @Upsert
    suspend fun upsertAll(specialties: List<SpecialtyEntity>)

    @Delete
    suspend fun delete(specialty: SpecialtyEntity)
}

@Dao
interface PageDao {
    @Query("SELECT * FROM pages WHERE documentId = :documentId ORDER BY pageIndex")
    fun observeByDocument(documentId: String): Flow<List<PageEntity>>

    @Upsert
    suspend fun upsertAll(pages: List<PageEntity>)
}

@Dao
interface PinDao {
    @Query("SELECT * FROM pins WHERE documentId = :documentId ORDER BY number")
    fun observeByDocument(documentId: String): Flow<List<PinEntity>>

    @Query("SELECT * FROM pins WHERE id = :id")
    suspend fun get(id: String): PinEntity?

    @Query("SELECT COALESCE(MAX(number), 0) + 1 FROM pins WHERE documentId = :documentId")
    suspend fun nextNumber(documentId: String): Int

    @Query("SELECT d.projectId AS ownerId, p.status AS status, COUNT(*) AS n FROM pins p JOIN documents d ON p.documentId = d.id GROUP BY d.projectId, p.status")
    fun observeCountsByProject(): Flow<List<StatusCount>>

    @Query("SELECT documentId AS ownerId, status, COUNT(*) AS n FROM pins WHERE documentId IN (SELECT id FROM documents WHERE projectId = :projectId) GROUP BY documentId, status")
    fun observeCountsByDocument(projectId: String): Flow<List<StatusCount>>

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
