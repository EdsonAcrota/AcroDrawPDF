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
import com.acrodraw.pdf.data.db.CustomFieldDao
import com.acrodraw.pdf.data.db.CustomFieldEntity
import com.acrodraw.pdf.data.db.FieldType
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
import com.acrodraw.pdf.data.export.ExportKind
import com.acrodraw.pdf.data.db.PersonDao
import com.acrodraw.pdf.data.db.PersonEntity
import com.acrodraw.pdf.data.export.ProjectExporter
import java.io.File
import kotlinx.coroutines.CancellationException
import javax.inject.Inject

data class DocumentSummary(val document: DocumentEntity, val statusCounts: Map<PinStatus, Int>)

@HiltViewModel
class ProjectViewModel @Inject constructor(
    savedState: SavedStateHandle,
    projectDao: ProjectDao,
    private val documentDao: DocumentDao,
    pinDao: PinDao,
    private val specialtyDao: SpecialtyDao,
    private val fieldDao: CustomFieldDao,
    private val importer: PdfImporter,
    private val documents: DocumentRepository,
    private val exporter: ProjectExporter,
    private val personDao: PersonDao,
) : ViewModel() {
    private val projectId: String = checkNotNull(savedState["projectId"])

    val project = projectDao.observe(projectId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val specialties = specialtyDao.observeByProject(projectId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Árbol de carpetas con sus planos; null mientras carga. Las carpetas vacías también aparecen. */
    val tree = combine(
        documentDao.observeByProject(projectId),
        pinDao.observeCountsByDocument(projectId),
        specialtyDao.observeByProject(projectId),
    ) { docs, counts, specialties ->
        val byDoc = counts.groupBy { it.ownerId }
        val summaries = docs
            .sortedBy { it.importedAt }
            .map { d -> DocumentSummary(d, byDoc[d.id].orEmpty().associate { it.status to it.n }) }
        buildFolderTree(specialties, summaries)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Catálogo de responsables del proyecto. */
    val people = personDao.observeByProject(projectId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun newPerson(name: String, company: String, role: String, specialtyId: String?, email: String, phone: String) {
        if (name.isBlank()) return
        viewModelScope.launch {
            personDao.upsert(PersonEntity(projectId = projectId, name = name, company = company, role = role, specialtyId = specialtyId, email = email, phone = phone))
        }
    }

    fun savePerson(person: PersonEntity) {
        viewModelScope.launch { personDao.upsert(person) }
    }

    fun deletePerson(person: PersonEntity) {
        viewModelScope.launch { personDao.delete(person.id) }
    }

    /** Campos adicionales de los pines de este proyecto. */
    val fields = fieldDao.observeByProject(projectId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun saveField(existing: CustomFieldEntity?, name: String, type: FieldType, options: String) {
        if (name.isBlank()) return
        viewModelScope.launch {
            fieldDao.upsert(
                existing?.copy(name = name.trim(), type = type, options = options.trim())
                    ?: CustomFieldEntity(projectId = projectId, name = name.trim(), type = type, options = options.trim(), sortOrder = fieldDao.nextOrder(projectId)),
            )
        }
    }

    /** Borra el campo y sus valores en todos los pines. */
    fun deleteField(field: CustomFieldEntity) {
        viewModelScope.launch { fieldDao.delete(field.id) }
    }

    private val _busy = MutableStateFlow(false)
    val busy = _busy.asStateFlow()

    /** PDF leído esperando confirmación (especialidad y separar hojas). */
    private val _pending = MutableStateFlow<PreparedImport?>(null)
    val pending = _pending.asStateFlow()

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    /** Texto de avance mientras se exporta; null si no hay exportación en curso. */
    private val _exporting = MutableStateFlow<String?>(null)
    val exporting = _exporting.asStateFlow()

    private val _exported = Channel<Pair<File, ExportKind>>(Channel.BUFFERED)
    val exported = _exported.receiveAsFlow()

    /** PDF de pendientes listo para mandarlo por correo a un responsable. */
    class Mail(val file: File, val to: String, val subject: String, val body: String)

    private val _mail = Channel<Mail>(Channel.BUFFERED)
    val mail = _mail.receiveAsFlow()

    fun mailPerson(person: PersonEntity) {
        if (_exporting.value != null || person.name.isBlank()) return
        _exporting.value = "Preparando los pendientes de ${person.name}…"
        viewModelScope.launch {
            try {
                val (file, subject, body) = exporter.exportForAssignee(projectId, person.name) { _exporting.value = it }
                _mail.send(Mail(file, person.email, subject, body))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _messages.send("No se pudo preparar el PDF: ${e.message ?: e.javaClass.simpleName}")
            } finally {
                _exporting.value = null
            }
        }
    }

    /** PDF de una especialidad (observaciones y/o RFI) para mandarlo a [to] (correos separados por coma). */
    fun mailSpecialty(specialty: SpecialtyEntity, observations: Boolean, rfis: Boolean, pendingOnly: Boolean, to: List<String>) {
        if (_exporting.value != null || (!observations && !rfis)) return
        _exporting.value = "Preparando ${specialty.name}…"
        viewModelScope.launch {
            try {
                val (file, subject, body) = exporter.exportForSpecialty(projectId, specialty.id, observations, rfis, pendingOnly) { _exporting.value = it }
                _mail.send(Mail(file, to.filter { it.isNotBlank() }.joinToString(","), subject, body))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _messages.send("No se pudo preparar el PDF: ${e.message ?: e.javaClass.simpleName}")
            } finally {
                _exporting.value = null
            }
        }
    }

    /** Fila nueva y vacía en la tabla de responsables. */
    fun addEmptyPerson() {
        viewModelScope.launch { personDao.upsert(PersonEntity(projectId = projectId, name = "")) }
    }

    fun export(kind: ExportKind) {
        if (_exporting.value != null) return
        _exporting.value = "Preparando ${kind.label.lowercase()}…"
        viewModelScope.launch {
            try {
                val file = exporter.export(projectId, kind) { _exporting.value = it }
                _exported.send(file to kind)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _messages.send("No se pudo exportar: ${e.message ?: e.javaClass.simpleName}")
            } finally {
                _exporting.value = null
            }
        }
    }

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
            _messages.send("Plano «${document.name}» enviado a la papelera.")
        }
    }

    /** Planos borrados en los últimos 30 días, para restaurarlos. */
    val deletedDocuments = documentDao.observeDeleted(projectId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun restore(document: DocumentEntity) {
        viewModelScope.launch {
            documents.restore(document.id)
            _messages.send("Plano «${document.name}» restaurado.")
        }
    }

    /** Crea (con [parent] como carpeta madre) o edita una carpeta. */
    fun saveFolder(existing: SpecialtyEntity?, parent: SpecialtyEntity?, name: String, color: Long) {
        if (name.isBlank()) return
        viewModelScope.launch {
            val s = existing?.copy(name = name.trim(), colorArgb = color)
                ?: SpecialtyEntity(
                    projectId = projectId,
                    name = name.trim(),
                    colorArgb = color,
                    sortOrder = specialtyDao.nextOrder(projectId),
                    parentId = parent?.id,
                )
            specialtyDao.upsert(s)
        }
    }

    fun moveFolder(folder: SpecialtyEntity, newParentId: String?) {
        if (newParentId == folder.id) return
        viewModelScope.launch { specialtyDao.upsert(folder.copy(parentId = newParentId)) }
    }

    /** Al borrar una carpeta, sus planos y subcarpetas suben a la carpeta madre; nada se pierde. */
    fun deleteFolder(folder: SpecialtyEntity) {
        viewModelScope.launch {
            documentDao.moveFolderContents(folder.id, folder.parentId)
            specialtyDao.reparentChildren(folder.id, folder.parentId)
            specialtyDao.delete(folder.id)
        }
    }
}
