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
import com.acrodraw.pdf.data.pdf.ImportResult
import com.acrodraw.pdf.data.pdf.PdfImporter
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

@HiltViewModel
class ProjectViewModel @Inject constructor(
    savedState: SavedStateHandle,
    projectDao: ProjectDao,
    documentDao: DocumentDao,
    pinDao: PinDao,
    private val importer: PdfImporter,
) : ViewModel() {
    private val projectId: String = checkNotNull(savedState["projectId"])

    val project = projectDao.observe(projectId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val documents = combine(
        documentDao.observeByProject(projectId),
        pinDao.observeCountsByDocument(projectId),
    ) { docs, counts ->
        val byDoc = counts.groupBy { it.ownerId }
        docs.map { d -> DocumentSummary(d, byDoc[d.id].orEmpty().associate { it.status to it.n }) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _importing = MutableStateFlow(false)
    val importing = _importing.asStateFlow()

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    fun import(uri: Uri, onImported: (String) -> Unit) {
        viewModelScope.launch {
            _importing.value = true
            when (val r = importer.import(projectId, uri)) {
                is ImportResult.Imported -> onImported(r.document.id)
                is ImportResult.AlreadyExists -> _messages.send("Ese PDF ya está en el proyecto como «${r.document.name}».")
                is ImportResult.Failed -> _messages.send(r.message)
            }
            _importing.value = false
        }
    }
}
