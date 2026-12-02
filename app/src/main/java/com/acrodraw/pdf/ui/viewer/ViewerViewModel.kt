package com.acrodraw.pdf.ui.viewer

import android.graphics.Bitmap
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.acrodraw.pdf.data.db.DocumentDao
import com.acrodraw.pdf.data.db.PageDao
import com.acrodraw.pdf.data.db.PinDao
import com.acrodraw.pdf.data.db.PinEntity
import com.acrodraw.pdf.data.db.LengthUnit
import com.acrodraw.pdf.data.db.MeasureDao
import com.acrodraw.pdf.data.db.MeasurementEntity
import com.acrodraw.pdf.data.db.MeasurementType
import com.acrodraw.pdf.data.db.PageEntity
import com.acrodraw.pdf.data.db.PageScaleEntity
import com.acrodraw.pdf.data.db.ScaleMethod
import com.acrodraw.pdf.data.measure.MeasureMath
import com.acrodraw.pdf.data.measure.NPoint
import com.acrodraw.pdf.data.db.CustomFieldDao
import com.acrodraw.pdf.data.db.CustomFieldEntity
import com.acrodraw.pdf.data.db.CustomFieldValueEntity
import com.acrodraw.pdf.data.db.PhotoDao
import com.acrodraw.pdf.data.db.PhotoEntity
import com.acrodraw.pdf.data.repo.PhotoRepository
import android.net.Uri
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import com.acrodraw.pdf.data.db.ProjectDao
import com.acrodraw.pdf.data.db.AnnotationDao
import com.acrodraw.pdf.data.db.AnnotationEntity
import com.acrodraw.pdf.data.db.AnnotationType
import com.acrodraw.pdf.data.db.PersonDao
import com.acrodraw.pdf.data.db.PersonEntity
import com.acrodraw.pdf.data.db.PinEventDao
import com.acrodraw.pdf.data.db.PinEventEntity
import com.acrodraw.pdf.data.db.PinEventType
import com.acrodraw.pdf.data.db.PinStatus
import com.acrodraw.pdf.data.db.SpecialtyDao
import com.acrodraw.pdf.data.db.AttachmentDao
import com.acrodraw.pdf.data.db.AttachmentEntity
import com.acrodraw.pdf.data.repo.AttachmentRepository
import com.acrodraw.pdf.data.repo.PendingAttachment
import com.acrodraw.pdf.data.export.ProjectExporter
import com.acrodraw.pdf.data.db.SpecialtyEntity
import com.acrodraw.pdf.data.pdf.PdfDocumentRenderer
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import javax.inject.Inject

@HiltViewModel
class ViewerViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val documentDao: DocumentDao,
    pageDao: PageDao,
    private val pinDao: PinDao,
    private val projectDao: ProjectDao,
    private val photoDao: PhotoDao,
    private val fieldDao: CustomFieldDao,
    private val photos: PhotoRepository,
    private val measureDao: MeasureDao,
    private val personDao: PersonDao,
    private val eventDao: PinEventDao,
    private val annotationDao: AnnotationDao,
    specialtyDao: SpecialtyDao,
    private val attachmentDao: AttachmentDao,
    private val attachments: AttachmentRepository,
    private val exporter: ProjectExporter,
) : ViewModel() {
    private val documentId: String = checkNotNull(savedState["documentId"])

    val document = documentDao.observe(documentId).stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val pages = pageDao.observeByDocument(documentId).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val pins: StateFlow<List<PinEntity>> = pinDao.observeByDocument(documentId).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Número de fotos por pin. */
    val photoCounts: StateFlow<Map<String, Int>> = photoDao.observeCountsByDocument(documentId)
        .map { list -> list.associate { it.ownerId to it.n } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** Campos adicionales definidos en el proyecto del plano. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val fields: StateFlow<List<CustomFieldEntity>> = document.filterNotNull()
        .flatMapLatest { fieldDao.observeByProject(it.projectId) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Catálogo de responsables del proyecto. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val people: StateFlow<List<PersonEntity>> = document.filterNotNull()
        .flatMapLatest { personDao.observeByProject(it.projectId) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Todas las carpetas del proyecto (para saber la especialidad del plano). */
    @OptIn(ExperimentalCoroutinesApi::class)
    val allFolders: StateFlow<List<SpecialtyEntity>> = document.filterNotNull()
        .flatMapLatest { specialtyDao.observeByProject(it.projectId) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Especialidades de primer nivel del proyecto, para mostrar la de cada responsable. */
    val specialties: StateFlow<List<SpecialtyEntity>> = allFolders
        .map { list -> list.filter { it.parentId == null } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Agrega al catálogo a alguien escrito a mano en la ficha. */
    fun addPerson(name: String, specialtyId: String?) {
        val projectId = document.value?.projectId ?: return
        if (name.isBlank() || people.value.any { it.name.equals(name.trim(), ignoreCase = true) }) return
        viewModelScope.launch { personDao.upsert(PersonEntity(projectId = projectId, name = name.trim(), specialtyId = specialtyId)) }
    }

    fun eventsOf(pinId: String): Flow<List<PinEventEntity>> = eventDao.observeByPin(pinId)

    /** Subsanación o comentario registrado a mano; puede cambiar el estado. */
    fun addEvent(pin: PinEntity, type: PinEventType, text: String, author: String, newStatus: PinStatus?, files: List<PendingAttachment> = emptyList()) {
        viewModelScope.launch {
            val changes = newStatus != null && newStatus != pin.status
            val event = PinEventEntity(pinId = pin.id, type = type, text = text.trim(), author = author.trim(), status = if (changes) newStatus else null)
            eventDao.upsert(event)
            if (files.isNotEmpty()) {
                _addingPhoto.value = true
                val failed = attachments.addAll(event.id, pin.id, files)
                _addingPhoto.value = false
                if (failed > 0) _messages.send(if (failed == 1) "No se pudo guardar un adjunto." else "No se pudieron guardar $failed adjuntos.")
            }
            if (changes) {
                val fresh = pinDao.get(pin.id) ?: pin
                pinDao.upsert(fresh.copy(status = newStatus!!, updatedAt = System.currentTimeMillis()))
            }
            touchProject()
        }
    }

    fun deleteEvent(event: PinEventEntity) {
        viewModelScope.launch {
            val files = attachmentDao.listByEvent(event.id)
            eventDao.delete(event)
            attachments.deleteFiles(files)
        }
    }

    fun attachmentsOf(pinId: String): Flow<List<AttachmentEntity>> = attachmentDao.observeByPin(pinId)

    fun attachmentName(uri: Uri) = attachments.displayName(uri)

    /** PDF listo para enviar por correo al responsable. */
    class Mail(val file: File, val to: String, val subject: String, val body: String)

    private val _mail = Channel<Mail>(Channel.BUFFERED)
    val mail = _mail.receiveAsFlow()

    private val _sending = MutableStateFlow<String?>(null)
    val sending = _sending.asStateFlow()

    /** Arma el PDF de una observación para su responsable y abre el correo. */
    fun mailPin(pin: PinEntity) {
        val projectId = document.value?.projectId ?: return
        val email = people.value.firstOrNull { it.name.trim().equals(pin.assignee.trim(), ignoreCase = true) }?.email.orEmpty()
        viewModelScope.launch {
            _sending.value = "Preparando el PDF…"
            val result = runCatching { exporter.exportForAssignee(projectId, pin.assignee, pinId = pin.id) { _sending.value = it } }
            _sending.value = null
            result.onSuccess { (file, subject, body) -> _mail.send(Mail(file, email, subject, body)) }
                .onFailure { _messages.send("No se pudo preparar el PDF: ${it.message ?: "error"}") }
        }
    }

    /** Anotaciones del plano (todas las páginas). */
    val annotations: StateFlow<List<AnnotationEntity>> = annotationDao.observeByDocument(documentId)
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun addAnnotation(pageIndex: Int, type: AnnotationType, points: List<NPoint>, text: String, color: Long, weight: Float) {
        viewModelScope.launch {
            annotationDao.upsert(
                AnnotationEntity(
                    documentId = documentId, pageIndex = pageIndex, type = type,
                    points = MeasureMath.encode(points), text = text, colorArgb = color, weight = weight,
                ),
            )
            touchProject()
        }
    }

    fun updateAnnotation(a: AnnotationEntity) {
        viewModelScope.launch { annotationDao.upsert(a) }
    }

    private var lastDeletedAnnotation: AnnotationEntity? = null

    fun deleteAnnotation(a: AnnotationEntity) {
        viewModelScope.launch {
            lastDeletedAnnotation = a
            annotationDao.delete(a)
        }
    }

    fun restoreAnnotation() {
        val a = lastDeletedAnnotation ?: return
        lastDeletedAnnotation = null
        viewModelScope.launch { annotationDao.upsert(a) }
    }

    fun photosOf(pinId: String): Flow<List<PhotoEntity>> = photoDao.observeByPin(pinId)

    fun valuesOf(pinId: String): Flow<Map<String, String>> =
        fieldDao.observeValues(pinId).map { list -> list.associate { it.fieldId to it.value } }

    private val _addingPhoto = MutableStateFlow(false)
    val addingPhoto = _addingPhoto.asStateFlow()

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    fun newCameraTarget() = photos.newCameraTarget()

    fun addPhotos(pinId: String, uris: List<Uri>, cleanup: File? = null) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _addingPhoto.value = true
            val failed = uris.count { !photos.add(pinId, it) }
            cleanup?.delete()
            _addingPhoto.value = false
            if (failed > 0) _messages.send(if (failed == 1) "No se pudo guardar una foto." else "No se pudieron guardar $failed fotos.")
            touchProject()
        }
    }

    fun updateCaption(photo: PhotoEntity, caption: String) {
        viewModelScope.launch { photos.updateCaption(photo, caption) }
    }

    fun deletePhoto(photo: PhotoEntity) {
        viewModelScope.launch { photos.delete(photo) }
    }

    fun setFieldValue(pinId: String, fieldId: String, value: String) {
        viewModelScope.launch {
            if (value.isBlank()) fieldDao.clearValue(pinId, fieldId)
            else fieldDao.upsertValue(CustomFieldValueEntity(pinId, fieldId, value))
        }
    }

    /** Escala calibrada por página (índice de página → escala). */
    val scales: StateFlow<Map<Int, PageScaleEntity>> = measureDao.observeScales(documentId)
        .map { list -> list.associateBy { it.pageIndex } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    val measurements: StateFlow<List<MeasurementEntity>> = measureDao.observeMeasurements(documentId)
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun saveScale(pageIndex: Int, method: ScaleMethod, metersPerPoint: Double, label: String) {
        viewModelScope.launch {
            measureDao.upsertScale(PageScaleEntity(documentId, pageIndex, method, metersPerPoint, LengthUnit.M, label))
            // Las mediciones ya hechas en esa página se recalculan con la nueva escala.
            val page = pages.value.getOrNull(pageIndex) ?: return@launch
            measurements.value.filter { it.pageIndex == pageIndex }.forEach { m ->
                measureDao.upsertMeasurement(m.copy(value = measureValue(m.type, MeasureMath.decode(m.points), page, metersPerPoint)))
            }
        }
    }

    fun addMeasurement(pageIndex: Int, type: MeasurementType, points: List<NPoint>) {
        val page = pages.value.getOrNull(pageIndex) ?: return
        val mpp = scales.value[pageIndex]?.metersPerPoint ?: return
        viewModelScope.launch {
            measureDao.upsertMeasurement(
                MeasurementEntity(
                    documentId = documentId,
                    pageIndex = pageIndex,
                    type = type,
                    points = MeasureMath.encode(points),
                    value = measureValue(type, points, page, mpp),
                    unit = LengthUnit.M,
                ),
            )
        }
    }

    fun updateMeasurement(m: MeasurementEntity) {
        viewModelScope.launch { measureDao.upsertMeasurement(m) }
    }

    fun deleteMeasurement(m: MeasurementEntity) {
        viewModelScope.launch { measureDao.deleteMeasurement(m) }
    }

    private val openMutex = Mutex()
    private var renderer: PdfDocumentRenderer? = null

    private suspend fun renderer(): PdfDocumentRenderer? = openMutex.withLock {
        renderer ?: documentDao.get(documentId)?.let { doc ->
            runCatching { PdfDocumentRenderer(File(doc.filePath)) }.getOrNull()?.also { renderer = it }
        }
    }

    /** Página del archivo: un plano separado de un PDF de varias hojas empieza en [DocumentEntity.firstPage]. */
    private fun filePage(index: Int) = (document.value?.firstPage ?: 0) + index

    suspend fun renderPage(index: Int, widthPx: Int): Bitmap? = renderer()?.renderPage(filePage(index), widthPx)

    suspend fun renderRegion(index: Int, outW: Int, outH: Int, scale: Float, leftPt: Float, topPt: Float): Bitmap? =
        renderer()?.renderRegion(filePage(index), outW, outH, scale, leftPt, topPt)

    /** Crea un pin en la posición normalizada y devuelve su id. */
    fun addPin(pageIndex: Int, x: Float, y: Float, rfi: Boolean = false, onCreated: (String) -> Unit) {
        viewModelScope.launch {
            val pin = PinEntity(
                isRfi = rfi,
                rfiNumber = if (rfi) pinDao.nextRfiNumber(documentId) else null,
                documentId = documentId,
                pageIndex = pageIndex,
                x = x.coerceIn(0f, 1f),
                y = y.coerceIn(0f, 1f),
                // El RFI usa su propio correlativo; el de observación se le da si pasa a ser observación.
                number = if (rfi) 0 else pinDao.nextNumber(documentId),
            )
            pinDao.upsert(pin)
            touchProject()
            onCreated(pin.id)
        }
    }

    fun updatePin(pin: PinEntity) {
        viewModelScope.launch {
            val before = pinDao.get(pin.id)
            pinDao.upsert(pin.copy(updatedAt = System.currentTimeMillis()))
            if (before != null) logChanges(before, pin)
            touchProject()
        }
    }

    /**
     * Anota en el historial los cambios de estado, de responsable y la respuesta del RFI.
     * Como la ficha guarda letra por letra, un cambio del mismo tipo hecho poco después
     * reemplaza al anterior en vez de llenar el historial.
     */
    private suspend fun logChanges(before: PinEntity, after: PinEntity) {
        if (before.status != after.status) record(after.id, PinEventType.STATUS, "", "", after.status)
        if (before.assignee.trim() != after.assignee.trim() && after.assignee.isNotBlank()) {
            record(after.id, PinEventType.ASSIGNED, after.assignee.trim(), "", null)
        }
        val answer = after.answer?.trim().orEmpty()
        val answerChanged = before.answer.orEmpty().trim() != answer || before.answeredBy.orEmpty() != after.answeredBy.orEmpty()
        if (after.isRfi && answer.isNotEmpty() && answerChanged) {
            record(after.id, PinEventType.ANSWER, answer, after.answeredBy.orEmpty().trim(), null)
        }
    }

    private suspend fun record(pinId: String, type: PinEventType, text: String, author: String, status: PinStatus?) {
        val last = eventDao.last(pinId)
        val now = System.currentTimeMillis()
        if (last != null && last.type == type && now - last.createdAt < COALESCE_MS) {
            eventDao.upsert(last.copy(text = text, author = author, status = status, createdAt = now))
        } else {
            eventDao.upsert(PinEventEntity(pinId = pinId, type = type, text = text, author = author, status = status, createdAt = now))
        }
    }

    /** Convierte la observación en RFI (asigna correlativo la primera vez) o la vuelve observación. */
    fun setRfi(pin: PinEntity, rfi: Boolean) {
        viewModelScope.launch {
            val number = pin.rfiNumber ?: if (rfi) pinDao.nextRfiNumber(documentId) else null
            val obsNumber = if (!rfi && pin.number == 0) pinDao.nextNumber(documentId) else pin.number
            pinDao.upsert(pin.copy(isRfi = rfi, rfiNumber = number, number = obsNumber, updatedAt = System.currentTimeMillis()))
            touchProject()
        }
    }

    fun movePin(id: String, x: Float, y: Float) {
        viewModelScope.launch {
            pinDao.get(id)?.let { pinDao.upsert(it.copy(x = x.coerceIn(0f, 1f), y = y.coerceIn(0f, 1f), updatedAt = System.currentTimeMillis())) }
        }
    }

    /** Copia de un pin borrado con sus fotos y campos, para poder deshacer. */
    class DeletedPin(
        val pin: PinEntity,
        val photos: List<PhotoEntity>,
        val values: List<CustomFieldValueEntity>,
        val events: List<PinEventEntity>,
        val attachments: List<AttachmentEntity>,
    )

    private var lastDeleted: DeletedPin? = null

    /** Borra el pin. Los archivos de sus fotos se conservan hasta que ya no se pueda deshacer. */
    fun deletePin(pin: PinEntity) {
        viewModelScope.launch {
            purgeDeleted()
            lastDeleted = DeletedPin(pin, photoDao.listByPin(pin.id), fieldDao.listValues(pin.id), eventDao.listByPin(pin.id), attachmentDao.listByPin(pin.id))
            pinDao.delete(pin)
        }
    }

    /** Deshacer: vuelve a insertar el pin con sus fotos y campos. */
    fun restorePin(pin: PinEntity) {
        viewModelScope.launch {
            val snapshot = lastDeleted?.takeIf { it.pin.id == pin.id }
            pinDao.upsert(pin)
            snapshot?.let {
                photoDao.upsertAll(it.photos)
                fieldDao.upsertValues(it.values)
                eventDao.upsertAll(it.events)
                attachmentDao.upsertAll(it.attachments)
            }
            lastDeleted = null
        }
    }

    /** Ya no se puede deshacer: borra los archivos de las fotos del último pin eliminado. */
    fun purgeDeleted() {
        lastDeleted?.photos?.forEach { File(it.filePath).delete(); File(it.thumbnailPath).delete() }
        lastDeleted?.attachments?.let { attachments.deleteFiles(it) }
        lastDeleted = null
    }

    private suspend fun touchProject() {
        document.value?.projectId?.let { projectDao.touch(it) }
    }

    companion object {
        /** Cambios del mismo tipo dentro de este lapso se juntan en un solo evento. */
        private const val COALESCE_MS = 3 * 60_000L

        /** Valor real: metros para distancia y polilínea, metros cuadrados para área. */
        fun measureValue(type: MeasurementType, points: List<NPoint>, page: PageEntity, metersPerPoint: Double): Double = when (type) {
            MeasurementType.AREA -> MeasureMath.areaPt2(points, page.widthPt, page.heightPt) * metersPerPoint * metersPerPoint
            else -> MeasureMath.lengthPt(points, page.widthPt, page.heightPt) * metersPerPoint
        }
    }

    override fun onCleared() {
        purgeDeleted()
        renderer?.close()
        renderer = null
    }
}
