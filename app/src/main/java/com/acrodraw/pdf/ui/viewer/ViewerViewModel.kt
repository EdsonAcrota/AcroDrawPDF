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
    fun addPin(pageIndex: Int, x: Float, y: Float, onCreated: (String) -> Unit) {
        viewModelScope.launch {
            val pin = PinEntity(
                documentId = documentId,
                pageIndex = pageIndex,
                x = x.coerceIn(0f, 1f),
                y = y.coerceIn(0f, 1f),
                number = pinDao.nextNumber(documentId),
            )
            pinDao.upsert(pin)
            touchProject()
            onCreated(pin.id)
        }
    }

    fun updatePin(pin: PinEntity) {
        viewModelScope.launch {
            pinDao.upsert(pin.copy(updatedAt = System.currentTimeMillis()))
            touchProject()
        }
    }

    /** Convierte la observación en RFI (asigna correlativo la primera vez) o la vuelve observación. */
    fun setRfi(pin: PinEntity, rfi: Boolean) {
        viewModelScope.launch {
            val number = pin.rfiNumber ?: if (rfi) pinDao.nextRfiNumber(documentId) else null
            pinDao.upsert(pin.copy(isRfi = rfi, rfiNumber = number, updatedAt = System.currentTimeMillis()))
            touchProject()
        }
    }

    fun movePin(id: String, x: Float, y: Float) {
        viewModelScope.launch {
            pinDao.get(id)?.let { pinDao.upsert(it.copy(x = x.coerceIn(0f, 1f), y = y.coerceIn(0f, 1f), updatedAt = System.currentTimeMillis())) }
        }
    }

    /** Copia de un pin borrado con sus fotos y campos, para poder deshacer. */
    class DeletedPin(val pin: PinEntity, val photos: List<PhotoEntity>, val values: List<CustomFieldValueEntity>)

    private var lastDeleted: DeletedPin? = null

    /** Borra el pin. Los archivos de sus fotos se conservan hasta que ya no se pueda deshacer. */
    fun deletePin(pin: PinEntity) {
        viewModelScope.launch {
            purgeDeleted()
            lastDeleted = DeletedPin(pin, photoDao.listByPin(pin.id), fieldDao.listValues(pin.id))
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
            }
            lastDeleted = null
        }
    }

    /** Ya no se puede deshacer: borra los archivos de las fotos del último pin eliminado. */
    fun purgeDeleted() {
        lastDeleted?.photos?.forEach { File(it.filePath).delete(); File(it.thumbnailPath).delete() }
        lastDeleted = null
    }

    private suspend fun touchProject() {
        document.value?.projectId?.let { projectDao.touch(it) }
    }

    companion object {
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
