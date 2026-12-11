package com.acrodraw.pdf.data.db

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface ProjectDao {
    @Query("SELECT * FROM projects WHERE archived = 0 AND deletedAt IS NULL ORDER BY updatedAt DESC")
    fun observeActive(): Flow<List<ProjectEntity>>

    @Query("SELECT * FROM projects WHERE id = :id")
    fun observe(id: String): Flow<ProjectEntity?>

    @Query("UPDATE projects SET updatedAt = :time WHERE id = :id")
    suspend fun touch(id: String, time: Long = System.currentTimeMillis())

    @Upsert
    suspend fun upsert(project: ProjectEntity)

    /** Borrado lógico; los triggers borran también todo su contenido. */
    @Query("UPDATE projects SET deletedAt = :time WHERE id = :id")
    suspend fun delete(id: String, time: Long = System.currentTimeMillis())
}

/** Conteo de pines por estado para un dueño (proyecto o documento). */
data class StatusCount(val ownerId: String, val status: PinStatus, val n: Int)

data class DocCount(val projectId: String, val n: Int)

data class OwnerCount(val ownerId: String, val n: Int)

@Dao
interface DocumentDao {
    @Query("SELECT * FROM documents WHERE projectId = :projectId AND deletedAt IS NULL ORDER BY importedAt DESC")
    fun observeByProject(projectId: String): Flow<List<DocumentEntity>>

    @Query("SELECT * FROM documents WHERE id = :id")
    fun observe(id: String): Flow<DocumentEntity?>

    @Query("SELECT * FROM documents WHERE id = :id")
    suspend fun get(id: String): DocumentEntity?

    @Query("SELECT * FROM documents WHERE projectId = :projectId AND sha256 = :sha AND deletedAt IS NULL LIMIT 1")
    suspend fun findBySha(projectId: String, sha: String): DocumentEntity?

    @Query("SELECT projectId, COUNT(*) AS n FROM documents WHERE deletedAt IS NULL GROUP BY projectId")
    fun observeCountsByProject(): Flow<List<DocCount>>

    /** Primer documento de cada proyecto, para la miniatura de la tarjeta. */
    @Query("SELECT * FROM documents d WHERE deletedAt IS NULL AND importedAt = (SELECT MIN(importedAt) FROM documents WHERE projectId = d.projectId AND deletedAt IS NULL)")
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

    /** Filas (borradas o no) que usan el archivo; el PDF solo se elimina al vaciar la papelera. */
    @Query("SELECT COUNT(*) FROM documents WHERE filePath = :filePath")
    suspend fun countUsingFile(filePath: String): Int

    /** Borrado lógico; los triggers ocultan también sus pines, fotos, mediciones y anotaciones. */
    @Query("UPDATE documents SET deletedAt = :time WHERE id = :id")
    suspend fun delete(id: String, time: Long = System.currentTimeMillis())

    /** Papelera del proyecto: planos borrados, el más reciente primero. */
    @Query("SELECT * FROM documents WHERE projectId = :projectId AND deletedAt IS NOT NULL ORDER BY deletedAt DESC")
    fun observeDeleted(projectId: String): Flow<List<DocumentEntity>>

    /** Restaura el plano y todo lo que se borró junto con él. */
    @Query("UPDATE documents SET deletedAt = NULL WHERE id = :id")
    suspend fun restore(id: String)
}

@Dao
interface SpecialtyDao {
    @Query("SELECT * FROM specialties WHERE projectId = :projectId AND deletedAt IS NULL ORDER BY sortOrder, name")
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

    @Query("UPDATE specialties SET deletedAt = :time WHERE id = :id")
    suspend fun delete(id: String, time: Long = System.currentTimeMillis())
}

@Dao
interface PageDao {
    @Query("SELECT * FROM pages WHERE documentId = :documentId AND deletedAt IS NULL ORDER BY pageIndex")
    fun observeByDocument(documentId: String): Flow<List<PageEntity>>

    @Upsert
    suspend fun upsertAll(pages: List<PageEntity>)
}

@Dao
interface PinDao {
    @Query("SELECT * FROM pins WHERE documentId = :documentId AND deletedAt IS NULL ORDER BY number")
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

    @Query("SELECT d.projectId AS ownerId, p.status AS status, COUNT(*) AS n FROM pins p JOIN documents d ON p.documentId = d.id " +
            "WHERE p.deletedAt IS NULL AND d.deletedAt IS NULL GROUP BY d.projectId, p.status")
    fun observeCountsByProject(): Flow<List<StatusCount>>

    @Query("SELECT documentId AS ownerId, status, COUNT(*) AS n FROM pins WHERE deletedAt IS NULL AND documentId IN " +
            "(SELECT id FROM documents WHERE projectId = :projectId AND deletedAt IS NULL) GROUP BY documentId, status")
    fun observeCountsByDocument(projectId: String): Flow<List<StatusCount>>

    @Upsert
    suspend fun upsert(pin: PinEntity)

    /** Borrado lógico; los triggers ocultan también sus fotos, campos e historial. */
    @Query("UPDATE pins SET deletedAt = :time WHERE id = :id")
    suspend fun delete(id: String, time: Long = System.currentTimeMillis())

    /** Deshacer un borrado: vuelve el pin con todo lo que se borró junto con él. */
    @Query("UPDATE pins SET deletedAt = NULL WHERE id = :id")
    suspend fun restore(id: String)
}

@Dao
interface PhotoDao {
    @Query("SELECT * FROM photos WHERE pinId = :pinId AND deletedAt IS NULL ORDER BY sortOrder, takenAt")
    fun observeByPin(pinId: String): Flow<List<PhotoEntity>>

    @Query("SELECT * FROM photos WHERE pinId = :pinId AND deletedAt IS NULL")
    suspend fun listByPin(pinId: String): List<PhotoEntity>

    @Query("SELECT COALESCE(MAX(sortOrder), -1) + 1 FROM photos WHERE pinId = :pinId")
    suspend fun nextOrder(pinId: String): Int

    /** Número de fotos por pin de un plano, para la lista de observaciones. */
    @Query("SELECT ph.pinId AS ownerId, COUNT(*) AS n FROM photos ph JOIN pins p ON ph.pinId = p.id " +
            "WHERE p.documentId = :documentId AND ph.deletedAt IS NULL AND p.deletedAt IS NULL GROUP BY ph.pinId")
    fun observeCountsByDocument(documentId: String): Flow<List<OwnerCount>>

    @Upsert
    suspend fun upsert(photo: PhotoEntity)

    @Upsert
    suspend fun upsertAll(photos: List<PhotoEntity>)

    @Query("UPDATE photos SET deletedAt = :time WHERE id = :id")
    suspend fun delete(id: String, time: Long = System.currentTimeMillis())
}

@Dao
interface CustomFieldDao {
    @Query("SELECT * FROM custom_fields WHERE projectId = :projectId AND deletedAt IS NULL ORDER BY sortOrder, name")
    fun observeByProject(projectId: String): Flow<List<CustomFieldEntity>>

    @Query("SELECT COALESCE(MAX(sortOrder), -1) + 1 FROM custom_fields WHERE projectId = :projectId")
    suspend fun nextOrder(projectId: String): Int

    @Upsert
    suspend fun upsert(field: CustomFieldEntity)

    @Query("UPDATE custom_fields SET deletedAt = :time WHERE id = :id")
    suspend fun delete(id: String, time: Long = System.currentTimeMillis())

    @Query("SELECT * FROM custom_field_values WHERE pinId = :pinId AND deletedAt IS NULL")
    fun observeValues(pinId: String): Flow<List<CustomFieldValueEntity>>

    @Query("SELECT * FROM custom_field_values WHERE pinId = :pinId AND deletedAt IS NULL")
    suspend fun listValues(pinId: String): List<CustomFieldValueEntity>

    @Upsert
    suspend fun upsertValue(value: CustomFieldValueEntity)

    @Upsert
    suspend fun upsertValues(values: List<CustomFieldValueEntity>)

    @Query("UPDATE custom_field_values SET deletedAt = :time WHERE pinId = :pinId AND fieldId = :fieldId AND deletedAt IS NULL")
    suspend fun clearValue(pinId: String, fieldId: String, time: Long = System.currentTimeMillis())
}

@Dao
interface MeasureDao {
    @Query("SELECT * FROM page_scales WHERE documentId = :documentId AND deletedAt IS NULL")
    fun observeScales(documentId: String): Flow<List<PageScaleEntity>>

    @Upsert
    suspend fun upsertScale(scale: PageScaleEntity)

    @Query("UPDATE page_scales SET deletedAt = :time WHERE documentId = :documentId AND pageIndex = :pageIndex AND deletedAt IS NULL")
    suspend fun clearScale(documentId: String, pageIndex: Int, time: Long = System.currentTimeMillis())

    @Query("SELECT * FROM measurements WHERE documentId = :documentId AND deletedAt IS NULL ORDER BY createdAt")
    fun observeMeasurements(documentId: String): Flow<List<MeasurementEntity>>

    @Upsert
    suspend fun upsertMeasurement(measurement: MeasurementEntity)

    @Query("UPDATE measurements SET deletedAt = :time WHERE id = :id")
    suspend fun deleteMeasurement(id: String, time: Long = System.currentTimeMillis())
}

/** Lecturas de una sola vez para exportar un proyecto completo. */
@Dao
interface ExportDao {
    @Query("SELECT * FROM projects WHERE id = :projectId AND deletedAt IS NULL")
    suspend fun project(projectId: String): ProjectEntity?

    @Query("SELECT * FROM specialties WHERE projectId = :projectId AND deletedAt IS NULL ORDER BY sortOrder, name")
    suspend fun specialties(projectId: String): List<SpecialtyEntity>

    @Query("SELECT * FROM documents WHERE projectId = :projectId AND deletedAt IS NULL ORDER BY name COLLATE NOCASE")
    suspend fun documents(projectId: String): List<DocumentEntity>

    @Query("SELECT pages.* FROM pages JOIN documents ON documents.id = pages.documentId " +
            "WHERE documents.projectId = :projectId AND pages.deletedAt IS NULL AND documents.deletedAt IS NULL")
    suspend fun pages(projectId: String): List<PageEntity>

    @Query("SELECT pins.* FROM pins JOIN documents ON documents.id = pins.documentId " +
            "WHERE documents.projectId = :projectId AND pins.deletedAt IS NULL AND documents.deletedAt IS NULL ORDER BY pins.number")
    suspend fun pins(projectId: String): List<PinEntity>

    @Query(
        "SELECT photos.* FROM photos JOIN pins ON pins.id = photos.pinId JOIN documents ON documents.id = pins.documentId " +
            "WHERE documents.projectId = :projectId AND photos.deletedAt IS NULL AND pins.deletedAt IS NULL AND documents.deletedAt IS NULL " +
            "ORDER BY photos.sortOrder, photos.takenAt",
    )
    suspend fun photos(projectId: String): List<PhotoEntity>

    @Query("SELECT * FROM custom_fields WHERE projectId = :projectId AND deletedAt IS NULL ORDER BY sortOrder")
    suspend fun fields(projectId: String): List<CustomFieldEntity>

    @Query(
        "SELECT custom_field_values.* FROM custom_field_values JOIN pins ON pins.id = custom_field_values.pinId " +
            "JOIN documents ON documents.id = pins.documentId WHERE documents.projectId = :projectId " +
            "AND custom_field_values.deletedAt IS NULL AND pins.deletedAt IS NULL AND documents.deletedAt IS NULL",
    )
    suspend fun values(projectId: String): List<CustomFieldValueEntity>

    @Query("SELECT page_scales.* FROM page_scales JOIN documents ON documents.id = page_scales.documentId " +
            "WHERE documents.projectId = :projectId AND page_scales.deletedAt IS NULL AND documents.deletedAt IS NULL")
    suspend fun scales(projectId: String): List<PageScaleEntity>

    @Query(
        "SELECT measurements.* FROM measurements JOIN documents ON documents.id = measurements.documentId " +
            "WHERE documents.projectId = :projectId AND measurements.deletedAt IS NULL AND documents.deletedAt IS NULL ORDER BY measurements.createdAt",
    )
    suspend fun measurements(projectId: String): List<MeasurementEntity>

    @Query(
        "SELECT pin_events.* FROM pin_events JOIN pins ON pins.id = pin_events.pinId JOIN documents ON documents.id = pins.documentId " +
            "WHERE documents.projectId = :projectId AND pin_events.deletedAt IS NULL AND pins.deletedAt IS NULL " +
            "AND documents.deletedAt IS NULL ORDER BY pin_events.createdAt",
    )
    suspend fun events(projectId: String): List<PinEventEntity>

    @Query(
        "SELECT annotations.* FROM annotations JOIN documents ON documents.id = annotations.documentId " +
            "WHERE documents.projectId = :projectId AND annotations.deletedAt IS NULL AND documents.deletedAt IS NULL ORDER BY annotations.createdAt",
    )
    suspend fun annotations(projectId: String): List<AnnotationEntity>

    @Query("SELECT * FROM people WHERE projectId = :projectId AND deletedAt IS NULL ORDER BY name COLLATE NOCASE")
    suspend fun people(projectId: String): List<PersonEntity>

    @Query(
        "SELECT attachments.* FROM attachments JOIN pins ON pins.id = attachments.pinId JOIN documents ON documents.id = pins.documentId " +
            "WHERE documents.projectId = :projectId AND attachments.deletedAt IS NULL AND pins.deletedAt IS NULL " +
            "AND documents.deletedAt IS NULL ORDER BY attachments.createdAt",
    )
    suspend fun attachments(projectId: String): List<AttachmentEntity>
}

@Dao
interface PersonDao {
    @Query("SELECT * FROM people WHERE projectId = :projectId AND deletedAt IS NULL ORDER BY name COLLATE NOCASE")
    fun observeByProject(projectId: String): Flow<List<PersonEntity>>

    @Upsert
    suspend fun upsert(person: PersonEntity)

    @Query("UPDATE people SET deletedAt = :time WHERE id = :id")
    suspend fun delete(id: String, time: Long = System.currentTimeMillis())
}

@Dao
interface PinEventDao {
    @Query("SELECT * FROM pin_events WHERE pinId = :pinId AND deletedAt IS NULL ORDER BY createdAt")
    fun observeByPin(pinId: String): Flow<List<PinEventEntity>>

    @Query("SELECT * FROM pin_events WHERE pinId = :pinId AND deletedAt IS NULL ORDER BY createdAt DESC LIMIT 1")
    suspend fun last(pinId: String): PinEventEntity?

    @Query("SELECT * FROM pin_events WHERE pinId = :pinId AND deletedAt IS NULL")
    suspend fun listByPin(pinId: String): List<PinEventEntity>

    @Upsert
    suspend fun upsert(event: PinEventEntity)

    @Upsert
    suspend fun upsertAll(events: List<PinEventEntity>)

    /** Borrado lógico; los triggers ocultan también sus adjuntos. */
    @Query("UPDATE pin_events SET deletedAt = :time WHERE id = :id")
    suspend fun delete(id: String, time: Long = System.currentTimeMillis())
}

@Dao
interface AnnotationDao {
    @Query("SELECT * FROM annotations WHERE documentId = :documentId AND deletedAt IS NULL ORDER BY createdAt")
    fun observeByDocument(documentId: String): Flow<List<AnnotationEntity>>

    @Upsert
    suspend fun upsert(annotation: AnnotationEntity)

    @Query("UPDATE annotations SET deletedAt = :time WHERE id = :id")
    suspend fun delete(id: String, time: Long = System.currentTimeMillis())
}

@Dao
interface AttachmentDao {
    @Query("SELECT * FROM attachments WHERE pinId = :pinId AND deletedAt IS NULL ORDER BY createdAt")
    fun observeByPin(pinId: String): Flow<List<AttachmentEntity>>

    @Query("SELECT * FROM attachments WHERE pinId = :pinId AND deletedAt IS NULL")
    suspend fun listByPin(pinId: String): List<AttachmentEntity>

    @Query("SELECT * FROM attachments WHERE eventId = :eventId AND deletedAt IS NULL")
    suspend fun listByEvent(eventId: String): List<AttachmentEntity>

    @Upsert
    suspend fun upsert(attachment: AttachmentEntity)

    @Upsert
    suspend fun upsertAll(attachments: List<AttachmentEntity>)
}

/**
 * Vaciado de la papelera: elimina de verdad lo que se borró hace tiempo.
 * Primero se leen las rutas de archivos para poder borrarlos del disco después.
 */
@Dao
interface TrashDao {
    @Query("SELECT filePath FROM documents WHERE deletedAt IS NOT NULL AND deletedAt < :cutoff")
    suspend fun documentFiles(cutoff: Long): List<String>

    @Query("SELECT id FROM documents WHERE deletedAt IS NOT NULL AND deletedAt < :cutoff")
    suspend fun documentIds(cutoff: Long): List<String>

    @Query("SELECT * FROM photos WHERE deletedAt IS NOT NULL AND deletedAt < :cutoff")
    suspend fun photos(cutoff: Long): List<PhotoEntity>

    @Query("SELECT * FROM attachments WHERE deletedAt IS NOT NULL AND deletedAt < :cutoff")
    suspend fun attachments(cutoff: Long): List<AttachmentEntity>

    /** Borra las filas; las claves foráneas eliminan en cascada lo que cuelga de ellas. */
    @Query("DELETE FROM projects WHERE deletedAt IS NOT NULL AND deletedAt < :cutoff")
    suspend fun purgeProjects(cutoff: Long)

    @Query("DELETE FROM documents WHERE deletedAt IS NOT NULL AND deletedAt < :cutoff")
    suspend fun purgeDocuments(cutoff: Long)

    @Query("DELETE FROM pins WHERE deletedAt IS NOT NULL AND deletedAt < :cutoff")
    suspend fun purgePins(cutoff: Long)

    @Query("DELETE FROM pin_events WHERE deletedAt IS NOT NULL AND deletedAt < :cutoff")
    suspend fun purgeEvents(cutoff: Long)

    @Query("DELETE FROM custom_fields WHERE deletedAt IS NOT NULL AND deletedAt < :cutoff")
    suspend fun purgeFields(cutoff: Long)

    /** Tablas hoja (nadie depende de ellas). */
    @Query("DELETE FROM specialties WHERE deletedAt IS NOT NULL AND deletedAt < :cutoff")
    suspend fun purgeSpecialties(cutoff: Long)

    @Query("DELETE FROM categories WHERE deletedAt IS NOT NULL AND deletedAt < :cutoff")
    suspend fun purgeCategories(cutoff: Long)

    @Query("DELETE FROM people WHERE deletedAt IS NOT NULL AND deletedAt < :cutoff")
    suspend fun purgePeople(cutoff: Long)

    @Query("DELETE FROM pages WHERE deletedAt IS NOT NULL AND deletedAt < :cutoff")
    suspend fun purgePages(cutoff: Long)

    @Query("DELETE FROM photos WHERE deletedAt IS NOT NULL AND deletedAt < :cutoff")
    suspend fun purgePhotos(cutoff: Long)

    @Query("DELETE FROM custom_field_values WHERE deletedAt IS NOT NULL AND deletedAt < :cutoff")
    suspend fun purgeValues(cutoff: Long)

    @Query("DELETE FROM page_scales WHERE deletedAt IS NOT NULL AND deletedAt < :cutoff")
    suspend fun purgeScales(cutoff: Long)

    @Query("DELETE FROM measurements WHERE deletedAt IS NOT NULL AND deletedAt < :cutoff")
    suspend fun purgeMeasurements(cutoff: Long)

    @Query("DELETE FROM annotations WHERE deletedAt IS NOT NULL AND deletedAt < :cutoff")
    suspend fun purgeAnnotations(cutoff: Long)

    @Query("DELETE FROM attachments WHERE deletedAt IS NOT NULL AND deletedAt < :cutoff")
    suspend fun purgeAttachments(cutoff: Long)

    @Query("SELECT COUNT(*) FROM documents WHERE filePath = :path")
    suspend fun documentsUsing(path: String): Int
}
