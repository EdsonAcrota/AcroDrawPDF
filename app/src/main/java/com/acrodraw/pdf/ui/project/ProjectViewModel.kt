package com.acrodraw.pdf.ui.project

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.acrodraw.pdf.data.db.DocumentDao
import com.acrodraw.pdf.data.db.DocumentEntity
import com.acrodraw.pdf.data.db.PinDao
import com.acrodraw.pdf.data.db.PinStatus
import com.acrodraw.pdf.data.db.ProjectDao
import com.acrodraw.pdf.data.db.SpecialtyDao
import com.acrodraw.pdf.data.db.SpecialtyEntity
import com.acrodraw.pdf.data.pdf.PdfImporter
import com.acrodraw.pdf.data.pdf.PrepareResult
import com.acrodraw.pdf.data.pdf.PreparedImport
import com.acrodraw.pdf.data.repo.DocumentRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class DocumentSummary(val document: DocumentEntity, val statusCounts: Map<PinStatus, Int>)

/** Carpeta de la pantalla del proyecto: una especialidad (o "Sin especialidad") con sus planos. */
data class SpecialtyFolder(val specialty: SpecialtyEntity?, val documents: List<DocumentSummary>) {
    val key get() = specialty?.id ?: NO_SPECIALTY
}

const val NO_SPECIALTY = "none"

@HiltViewModel
class ProjectViewModel @Inject constructor(
    savedState: SavedStateHandle,
    projectDao: ProjectDao,
    private val documentDao: DocumentDao,
    pinDao: PinDao,
    private val specialtyDao: SpecialtyDao,
    private val importer: PdfImporter,
    private val documents: DocumentRepository,
) : ViewModel() {
    private val projectId: String = checkNotNull(savedState["projectId"])

    val project = projectDao.observe(projectId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val specialties = specialtyDao.observeByProject(projectId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** null mientras carga. Las especialidades vacías también aparecen, para poder usarlas. */
    val folders = combine(
        documentDao.observeByProject(projectId),
        pinDao.observeCountsByDocument(projectId),
        specialtyDao.observeByProject(projectId),
    ) { docs, counts, specialties ->
        val byDoc = counts.groupBy { it.ownerId }
        val summaries = docs
            .sortedBy { it.importedAt }
            .map { d -> DocumentSummary(d, byDoc[d.id].orEmpty().associate { it.status to it.n }) }
        val known = specialties.map { it.id }.toSet()
        val bySpecialty = summaries.groupBy { s -> s.document.specialtyId?.takeIf { it in known } }
        specialties.map { SpecialtyFolder(it, bySpecialty[it.id].orEmpty()) } +
            listOfNotNull(bySpecialty[null]?.let { SpecialtyFolder(null, it) })
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _busy = MutableStateFlow(false)
    val busy = _busy.asStateFlow()

    /** PDF leído esperando confirmación (especialidad y separar hojas). */
    private val _pending = MutableStateFlow<PreparedImport?>(null)
    val pending = _pending.asStateFlow()

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    fun startImport(uri: Uri) {
        viewModelScope.launch {
            _busy.value = true
            when (val r = importer.prepare(projectId, uri)) {
                is PrepareResult.Ready -> _pending.value = r.import
                is PrepareResult.Failed -> _messages.send(r.message)
            }
            _busy.value = false
        }
    }

    fun confirmImport(specialtyId: String?, splitSheets: Boolean, onSingle: (String) -> Unit) {
        val prepared = _pending.value ?: return
        _pending.value = null
        viewModelScope.launch {
            _busy.value = true
            val ids = importer.commit(projectId, prepared, specialtyId, splitSheets)
            _busy.value = false
            if (ids.size == 1) onSingle(ids.first()) else _messages.send("Se crearon ${ids.size} planos, uno por hoja.")
        }
    }

    fun cancelImport() {
        _pending.value?.let(importer::discard)
        _pending.value = null
    }

    fun rename(document: DocumentEntity, name: String) {
        if (name.isBlank()) return
        viewModelScope.launch { documents.rename(document.id, name) }
    }

    fun setSpecialty(document: DocumentEntity, specialtyId: String?) {
        viewModelScope.launch { documents.setSpecialty(document.id, specialtyId) }
    }

    fun delete(document: DocumentEntity) {
        viewModelScope.launch {
            documents.delete(document)
            _messages.send("Plano «${document.name}» eliminado.")
        }
    }

    fun saveSpecialty(existing: SpecialtyEntity?, name: String, color: Long) {
        if (name.isBlank()) return
        viewModelScope.launch {
            val s = existing?.copy(name = name.trim(), colorArgb = color)
                ?: SpecialtyEntity(projectId = projectId, name = name.trim(), colorArgb = color, sortOrder = specialtyDao.nextOrder(projectId))
            specialtyDao.upsert(s)
        }
    }

    /** Los planos de la especialidad borrada pasan a "Sin especialidad"; no se borran. */
    fun deleteSpecialty(specialty: SpecialtyEntity) {
        viewModelScope.launch {
            documentDao.clearSpecialty(specialty.id)
            specialtyDao.delete(specialty)
        }
    }
}
