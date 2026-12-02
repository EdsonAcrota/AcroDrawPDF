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

data class OwnerCount(val ownerId: String, val n: Int)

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

    /** Siguiente correlativo de observación del proyecto al que pertenece el plano (OBS-001…). */
    @Query(
        "SELECT COALESCE(MAX(p.number), 0) + 1 FROM pins p JOIN documents d ON p.documentId = d.id " +
            "WHERE d.projectId = (SELECT projectId FROM documents WHERE id = :documentId)",
    )
    suspend fun nextNumber(documentId: String): Int

    /** Siguiente correlativo de RFI del proyecto al que pertenece el plano. */
    @Query(
        "SELECT COALESCE(MAX(p.rfiNumber), 0) + 1 FROM pins p JOIN documents d ON p.documentId = d.id " +
            "WHERE d.projectId = (SELECT projectId FROM documents WHERE id = :documentId)",
    )
    suspend fun nextRfiNumber(documentId: String): Int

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
    @Query("SELECT * FROM photos WHERE pinId = :pinId ORDER BY sortOrder, takenAt")
    fun observeByPin(pinId: String): Flow<List<PhotoEntity>>

    @Query("SELECT * FROM photos WHERE pinId = :pinId")
    suspend fun listByPin(pinId: String): List<PhotoEntity>

    @Query("SELECT COALESCE(MAX(sortOrder), -1) + 1 FROM photos WHERE pinId = :pinId")
    suspend fun nextOrder(pinId: String): Int

    /** Número de fotos por pin de un plano, para la lista de observaciones. */
    @Query("SELECT ph.pinId AS ownerId, COUNT(*) AS n FROM photos ph JOIN pins p ON ph.pinId = p.id WHERE p.documentId = :documentId GROUP BY ph.pinId")
    fun observeCountsByDocument(documentId: String): Flow<List<OwnerCount>>

    @Upsert
    suspend fun upsert(photo: PhotoEntity)

    @Upsert
    suspend fun upsertAll(photos: List<PhotoEntity>)

    @Delete
    suspend fun delete(photo: PhotoEntity)
}

@Dao
interface CustomFieldDao {
    @Query("SELECT * FROM custom_fields WHERE projectId = :projectId ORDER BY sortOrder, name")
    fun observeByProject(projectId: String): Flow<List<CustomFieldEntity>>

    @Query("SELECT COALESCE(MAX(sortOrder), -1) + 1 FROM custom_fields WHERE projectId = :projectId")
    suspend fun nextOrder(projectId: String): Int

    @Upsert
    suspend fun upsert(field: CustomFieldEntity)

    @Delete
    suspend fun delete(field: CustomFieldEntity)

    @Query("SELECT * FROM custom_field_values WHERE pinId = :pinId")
    fun observeValues(pinId: String): Flow<List<CustomFieldValueEntity>>

    @Query("SELECT * FROM custom_field_values WHERE pinId = :pinId")
    suspend fun listValues(pinId: String): List<CustomFieldValueEntity>

    @Upsert
    suspend fun upsertValue(value: CustomFieldValueEntity)

    @Upsert
    suspend fun upsertValues(values: List<CustomFieldValueEntity>)

    @Query("DELETE FROM custom_field_values WHERE pinId = :pinId AND fieldId = :fieldId")
    suspend fun clearValue(pinId: String, fieldId: String)
}

@Dao
interface MeasureDao {
    @Query("SELECT * FROM page_scales WHERE documentId = :documentId")
    fun observeScales(documentId: String): Flow<List<PageScaleEntity>>

    @Upsert
    suspend fun upsertScale(scale: PageScaleEntity)

    @Query("DELETE FROM page_scales WHERE documentId = :documentId AND pageIndex = :pageIndex")
    suspend fun clearScale(documentId: String, pageIndex: Int)

    @Query("SELECT * FROM measurements WHERE documentId = :documentId ORDER BY createdAt")
    fun observeMeasurements(documentId: String): Flow<List<MeasurementEntity>>

    @Upsert
    suspend fun upsertMeasurement(measurement: MeasurementEntity)

    @Delete
    suspend fun deleteMeasurement(measurement: MeasurementEntity)
}

/** Lecturas de una sola vez para exportar un proyecto completo. */
@Dao
interface ExportDao {
    @Query("SELECT * FROM projects WHERE id = :projectId")
    suspend fun project(projectId: String): ProjectEntity?

    @Query("SELECT * FROM specialties WHERE projectId = :projectId ORDER BY sortOrder, name")
    suspend fun specialties(projectId: String): List<SpecialtyEntity>

    @Query("SELECT * FROM documents WHERE projectId = :projectId ORDER BY name COLLATE NOCASE")
    suspend fun documents(projectId: String): List<DocumentEntity>

    @Query("SELECT pages.* FROM pages JOIN documents ON documents.id = pages.documentId WHERE documents.projectId = :projectId")
    suspend fun pages(projectId: String): List<PageEntity>

    @Query("SELECT pins.* FROM pins JOIN documents ON documents.id = pins.documentId WHERE documents.projectId = :projectId ORDER BY pins.number")
    suspend fun pins(projectId: String): List<PinEntity>

    @Query(
        "SELECT photos.* FROM photos JOIN pins ON pins.id = photos.pinId JOIN documents ON documents.id = pins.documentId " +
            "WHERE documents.projectId = :projectId ORDER BY photos.sortOrder, photos.takenAt",
    )
    suspend fun photos(projectId: String): List<PhotoEntity>

    @Query("SELECT * FROM custom_fields WHERE projectId = :projectId ORDER BY sortOrder")
    suspend fun fields(projectId: String): List<CustomFieldEntity>

    @Query(
        "SELECT custom_field_values.* FROM custom_field_values JOIN pins ON pins.id = custom_field_values.pinId " +
            "JOIN documents ON documents.id = pins.documentId WHERE documents.projectId = :projectId",
    )
    suspend fun values(projectId: String): List<CustomFieldValueEntity>

    @Query("SELECT page_scales.* FROM page_scales JOIN documents ON documents.id = page_scales.documentId WHERE documents.projectId = :projectId")
    suspend fun scales(projectId: String): List<PageScaleEntity>

    @Query(
        "SELECT measurements.* FROM measurements JOIN documents ON documents.id = measurements.documentId " +
            "WHERE documents.projectId = :projectId ORDER BY measurements.createdAt",
    )
    suspend fun measurements(projectId: String): List<MeasurementEntity>

    @Query(
        "SELECT pin_events.* FROM pin_events JOIN pins ON pins.id = pin_events.pinId JOIN documents ON documents.id = pins.documentId " +
            "WHERE documents.projectId = :projectId ORDER BY pin_events.createdAt",
    )
    suspend fun events(projectId: String): List<PinEventEntity>

    @Query(
        "SELECT annotations.* FROM annotations JOIN documents ON documents.id = annotations.documentId " +
            "WHERE documents.projectId = :projectId ORDER BY annotations.createdAt",
    )
    suspend fun annotations(projectId: String): List<AnnotationEntity>

    @Query("SELECT * FROM people WHERE projectId = :projectId ORDER BY name COLLATE NOCASE")
    suspend fun people(projectId: String): List<PersonEntity>

    @Query(
        "SELECT attachments.* FROM attachments JOIN pins ON pins.id = attachments.pinId JOIN documents ON documents.id = pins.documentId " +
            "WHERE documents.projectId = :projectId ORDER BY attachments.createdAt",
    )
    suspend fun attachments(projectId: String): List<AttachmentEntity>
}

@Dao
interface PersonDao {
    @Query("SELECT * FROM people WHERE projectId = :projectId ORDER BY name COLLATE NOCASE")
    fun observeByProject(projectId: String): Flow<List<PersonEntity>>

    @Upsert
    suspend fun upsert(person: PersonEntity)

    @Delete
    suspend fun delete(person: PersonEntity)
}

@Dao
interface PinEventDao {
    @Query("SELECT * FROM pin_events WHERE pinId = :pinId ORDER BY createdAt")
    fun observeByPin(pinId: String): Flow<List<PinEventEntity>>

    @Query("SELECT * FROM pin_events WHERE pinId = :pinId ORDER BY createdAt DESC LIMIT 1")
    suspend fun last(pinId: String): PinEventEntity?

    @Query("SELECT * FROM pin_events WHERE pinId = :pinId")
    suspend fun listByPin(pinId: String): List<PinEventEntity>

    @Upsert
    suspend fun upsert(event: PinEventEntity)

    @Upsert
    suspend fun upsertAll(events: List<PinEventEntity>)

    @Delete
    suspend fun delete(event: PinEventEntity)
}

@Dao
interface AnnotationDao {
    @Query("SELECT * FROM annotations WHERE documentId = :documentId ORDER BY createdAt")
    fun observeByDocument(documentId: String): Flow<List<AnnotationEntity>>

    @Upsert
    suspend fun upsert(annotation: AnnotationEntity)

    @Delete
    suspend fun delete(annotation: AnnotationEntity)
}

@Dao
interface AttachmentDao {
    @Query("SELECT * FROM attachments WHERE pinId = :pinId ORDER BY createdAt")
    fun observeByPin(pinId: String): Flow<List<AttachmentEntity>>

    @Query("SELECT * FROM attachments WHERE pinId = :pinId")
    suspend fun listByPin(pinId: String): List<AttachmentEntity>

    @Query("SELECT * FROM attachments WHERE eventId = :eventId")
    suspend fun listByEvent(eventId: String): List<AttachmentEntity>

    @Upsert
    suspend fun upsert(attachment: AttachmentEntity)

    @Upsert
    suspend fun upsertAll(attachments: List<AttachmentEntity>)
}
