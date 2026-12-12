package com.acrodraw.pdf.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.acrodraw.pdf.data.db.DocumentDao
import com.acrodraw.pdf.data.db.PinDao
import com.acrodraw.pdf.data.db.PinStatus
import com.acrodraw.pdf.data.db.ProjectDao
import com.acrodraw.pdf.data.db.ProjectEntity
import com.acrodraw.pdf.data.db.DEFAULT_SPECIALTIES
import com.acrodraw.pdf.data.db.SpecialtyDao
import com.acrodraw.pdf.data.db.SpecialtyEntity
import com.acrodraw.pdf.data.repo.TrashRepository
import com.acrodraw.pdf.data.cloud.AuthRepository
import com.acrodraw.pdf.data.cloud.SyncWorker
import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ProjectSummary(
    val project: ProjectEntity,
    val documentCount: Int,
    val statusCounts: Map<PinStatus, Int>,
    /** Id del primer plano, para mostrar su miniatura. */
    val coverDocumentId: String?,
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val projectDao: ProjectDao,
    private val specialtyDao: SpecialtyDao,
    documentDao: DocumentDao,
    pinDao: PinDao,
    trash: TrashRepository,
    auth: AuthRepository,
    @ApplicationContext context: Context,
) : ViewModel() {
    /** Cuenta de la nube conectada en este teléfono (null si no hay). */
    val account = auth.account

    init {
        // Lo borrado hace más de 30 días se elimina de verdad (filas y archivos).
        viewModelScope.launch { runCatching { trash.purgeOld() } }
        // Con cuenta conectada: sincroniza al abrir y luego cada 15 minutos.
        if (auth.account.value != null) {
            SyncWorker.schedule(context)
            SyncWorker.runSoon(context)
        }
    }

    /** null mientras carga; lista vacía si no hay proyectos. */
    val projects: StateFlow<List<ProjectSummary>?> = combine(
        projectDao.observeActive(),
        documentDao.observeCountsByProject(),
        pinDao.observeCountsByProject(),
        documentDao.observeFirstDocuments(),
    ) { projects, docCounts, statusCounts, firstDocs ->
        val docs = docCounts.associate { it.projectId to it.n }
        val covers = firstDocs.associate { it.projectId to it.id }
        val statuses = statusCounts.groupBy { it.ownerId }
        projects.map { p ->
            ProjectSummary(
                project = p,
                documentCount = docs[p.id] ?: 0,
                statusCounts = statuses[p.id].orEmpty().associate { it.status to it.n },
                coverDocumentId = covers[p.id],
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun createProject(name: String, client: String, onCreated: (String) -> Unit) {
        val project = ProjectEntity(name = name.trim(), client = client.trim())
        viewModelScope.launch {
            projectDao.upsert(project)
            specialtyDao.upsertAll(
                DEFAULT_SPECIALTIES.mapIndexed { i, (n, color) ->
                    SpecialtyEntity(projectId = project.id, name = n, colorArgb = color, sortOrder = i)
                },
            )
            onCreated(project.id)
        }
    }
}
