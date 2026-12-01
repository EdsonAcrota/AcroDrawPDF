package com.acrodraw.pdf.ui.viewer

import android.graphics.Bitmap
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.acrodraw.pdf.data.db.DocumentDao
import com.acrodraw.pdf.data.db.PageDao
import com.acrodraw.pdf.data.db.PinDao
import com.acrodraw.pdf.data.db.PinEntity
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
) : ViewModel() {
    private val documentId: String = checkNotNull(savedState["documentId"])

    val document = documentDao.observe(documentId).stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val pages = pageDao.observeByDocument(documentId).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val pins: StateFlow<List<PinEntity>> = pinDao.observeByDocument(documentId).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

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

    fun movePin(id: String, x: Float, y: Float) {
        viewModelScope.launch {
            pinDao.get(id)?.let { pinDao.upsert(it.copy(x = x.coerceIn(0f, 1f), y = y.coerceIn(0f, 1f), updatedAt = System.currentTimeMillis())) }
        }
    }

    fun deletePin(pin: PinEntity) {
        viewModelScope.launch { pinDao.delete(pin) }
    }

    /** Deshacer: vuelve a insertar el pin tal como estaba. */
    fun restorePin(pin: PinEntity) {
        viewModelScope.launch { pinDao.upsert(pin) }
    }

    private suspend fun touchProject() {
        document.value?.projectId?.let { projectDao.touch(it) }
    }

    override fun onCleared() {
        renderer?.close()
        renderer = null
    }
}
