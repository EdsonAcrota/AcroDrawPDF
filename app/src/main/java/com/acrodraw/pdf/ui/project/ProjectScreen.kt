package com.acrodraw.pdf.ui.project

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.acrodraw.pdf.data.db.DocumentEntity
import com.acrodraw.pdf.data.db.SpecialtyEntity
import com.acrodraw.pdf.ui.components.DocumentThumbnail
import com.acrodraw.pdf.ui.components.StatusCounts

/** Diálogo abierto en la pantalla del proyecto. */
private sealed interface ProjectDialog {
    data class Rename(val doc: DocumentEntity) : ProjectDialog
    data class Move(val doc: DocumentEntity) : ProjectDialog
    data class Delete(val doc: DocumentEntity) : ProjectDialog
    data class EditSpecialty(val specialty: SpecialtyEntity?) : ProjectDialog
    data class DeleteSpecialty(val specialty: SpecialtyEntity) : ProjectDialog
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectScreen(onBack: () -> Unit, onOpenDocument: (String) -> Unit, viewModel: ProjectViewModel = hiltViewModel()) {
    val project by viewModel.project.collectAsStateWithLifecycle()
    val folders by viewModel.folders.collectAsStateWithLifecycle()
    val specialties by viewModel.specialties.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val pending by viewModel.pending.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var collapsed by remember { mutableStateOf(setOf<String>()) }
    var dialog by remember { mutableStateOf<ProjectDialog?>(null) }
    /** Especialidad preseleccionada al importar desde una carpeta. */
    var importInto by remember { mutableStateOf<String?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.startImport(uri)
    }
    fun pickPdf(specialtyId: String?) {
        if (busy) return
        importInto = specialtyId
        picker.launch(arrayOf("application/pdf"))
    }
    LaunchedEffect(Unit) { viewModel.messages.collect { snackbar.showSnackbar(it) } }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Column {
                            Text(project?.name.orEmpty(), style = MaterialTheme.typography.titleLarge, maxLines = 1)
                            project?.client?.takeIf { it.isNotBlank() }?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    },
                    navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Atrás") } },
                    actions = {
                        IconButton(onClick = { dialog = ProjectDialog.EditSpecialty(null) }) {
                            Icon(Icons.Outlined.CreateNewFolder, "Nueva especialidad")
                        }
                    },
                )
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { pickPdf(null) },
                icon = { Icon(Icons.Outlined.PictureAsPdf, null) },
                text = { Text(if (busy) "Importando…" else "Importar PDF") },
            )
        },
    ) { padding ->
        val list = folders
        if (list == null) {
            Box(Modifier.fillMaxSize().padding(padding), Alignment.Center) { CircularProgressIndicator() }
        } else LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 200.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp, bottom = 96.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            list.forEach { folder ->
                val open = folder.key !in collapsed
                item(key = "h-${folder.key}", span = { GridItemSpan(maxLineSpan) }) {
                    FolderHeader(
                        folder = folder,
                        open = open,
                        onToggle = { collapsed = if (open) collapsed + folder.key else collapsed - folder.key },
                        onImport = { pickPdf(folder.specialty?.id) },
                        onEdit = folder.specialty?.let { s -> { dialog = ProjectDialog.EditSpecialty(s) } },
                        onDelete = folder.specialty?.let { s -> { dialog = ProjectDialog.DeleteSpecialty(s) } },
                    )
                }
                if (open) {
                    if (folder.documents.isEmpty()) {
                        item(key = "e-${folder.key}", span = { GridItemSpan(maxLineSpan) }) {
                            Text(
                                "Sin planos. Usa «Importar PDF» o el menú de un plano para moverlo aquí.",
                                Modifier.padding(start = 44.dp, bottom = 4.dp),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    items(folder.documents, key = { it.document.id }) { summary ->
                        DocumentCard(
                            summary,
                            onClick = { onOpenDocument(summary.document.id) },
                            onRename = { dialog = ProjectDialog.Rename(summary.document) },
                            onMove = { dialog = ProjectDialog.Move(summary.document) },
                            onDelete = { dialog = ProjectDialog.Delete(summary.document) },
                        )
                    }
                }
            }
        }
    }

    pending?.let { prepared ->
        ImportDialog(
            prepared = prepared,
            specialties = specialties,
            initialSpecialty = importInto,
            onDismiss = viewModel::cancelImport,
            onImport = { specialtyId, split -> viewModel.confirmImport(specialtyId, split, onOpenDocument) },
        )
    }

    when (val d = dialog) {
        is ProjectDialog.Rename -> TextInputDialog(
            title = "Renombrar plano", initial = d.doc.name, label = "Nombre", confirm = "Guardar",
            onDismiss = { dialog = null },
            onConfirm = { viewModel.rename(d.doc, it); dialog = null },
        )
        is ProjectDialog.Move -> SpecialtyPickerDialog(
            specialties = specialties, current = d.doc.specialtyId,
            onDismiss = { dialog = null },
            onPick = { viewModel.setSpecialty(d.doc, it); dialog = null },
        )
        is ProjectDialog.Delete -> ConfirmDialog(
            title = "¿Eliminar plano?",
            message = "Se borrará «${d.doc.name}» con todas sus observaciones. No se puede deshacer.",
            confirm = "Eliminar",
            onDismiss = { dialog = null },
            onConfirm = { viewModel.delete(d.doc); dialog = null },
        )
        is ProjectDialog.EditSpecialty -> SpecialtyEditDialog(
            existing = d.specialty,
            onDismiss = { dialog = null },
            onSave = { name, color -> viewModel.saveSpecialty(d.specialty, name, color); dialog = null },
        )
        is ProjectDialog.DeleteSpecialty -> ConfirmDialog(
            title = "¿Eliminar «${d.specialty.name}»?",
            message = "Sus planos no se borran: pasan a «Sin especialidad».",
            confirm = "Eliminar",
            onDismiss = { dialog = null },
            onConfirm = { viewModel.deleteSpecialty(d.specialty); dialog = null },
        )
        null -> Unit
    }
}

@Composable
private fun FolderHeader(
    folder: SpecialtyFolder,
    open: Boolean,
    onToggle: () -> Unit,
    onImport: () -> Unit,
    onEdit: (() -> Unit)?,
    onDelete: (() -> Unit)?,
) {
    val rotation by animateFloatAsState(if (open) 0f else -90f, label = "chevron")
    var menu by remember { mutableStateOf(false) }
    val color = folder.specialty?.let { Color(it.colorArgb) } ?: MaterialTheme.colorScheme.outline
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
    ) {
        Row(
            Modifier.clickable(onClick = onToggle).padding(start = 8.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.ExpandMore, if (open) "Plegar" else "Desplegar", Modifier.rotate(rotation))
            Spacer(Modifier.width(8.dp))
            Box(Modifier.size(28.dp).background(color.copy(alpha = 0.15f), CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Folder, null, Modifier.size(18.dp), tint = color)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(folder.specialty?.name ?: "Sin especialidad", style = MaterialTheme.typography.titleSmall)
                Text(
                    when (folder.documents.size) { 0 -> "Vacía"; 1 -> "1 plano"; else -> "${folder.documents.size} planos" },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "Opciones de la carpeta") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text("Importar PDF aquí") },
                        leadingIcon = { Icon(Icons.Outlined.PictureAsPdf, null) },
                        onClick = { menu = false; onImport() },
                    )
                    onEdit?.let {
                        DropdownMenuItem(text = { Text("Editar especialidad") }, leadingIcon = { Icon(Icons.Outlined.Edit, null) }, onClick = { menu = false; it() })
                    }
                    onDelete?.let {
                        DropdownMenuItem(text = { Text("Eliminar especialidad") }, leadingIcon = { Icon(Icons.Outlined.Delete, null) }, onClick = { menu = false; it() })
                    }
                }
            }
        }
    }
}

@Composable
private fun DocumentCard(
    summary: DocumentSummary,
    onClick: () -> Unit,
    onRename: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit,
) {
    val doc = summary.document
    var menu by remember { mutableStateOf(false) }
    ElevatedCard(onClick = onClick) {
        DocumentThumbnail(doc.id, Modifier.fillMaxWidth().aspectRatio(1.414f).clip(MaterialTheme.shapes.medium))
        Row(Modifier.padding(start = 12.dp, top = 8.dp, bottom = 12.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(doc.name, style = MaterialTheme.typography.titleSmall, maxLines = 2)
                Spacer(Modifier.height(4.dp))
                Text(
                    if (doc.pageCount == 1) "1 página" else "${doc.pageCount} páginas",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                if (summary.statusCounts.isEmpty()) {
                    Text("Sin observaciones", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    StatusCounts(summary.statusCounts)
                }
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "Opciones del plano") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Renombrar") }, leadingIcon = { Icon(Icons.Outlined.Edit, null) }, onClick = { menu = false; onRename() })
                    DropdownMenuItem(text = { Text("Cambiar especialidad") }, leadingIcon = { Icon(Icons.Outlined.DriveFileMove, null) }, onClick = { menu = false; onMove() })
                    DropdownMenuItem(
                        text = { Text("Eliminar", color = MaterialTheme.colorScheme.error) },
                        leadingIcon = { Icon(Icons.Outlined.Delete, null, tint = MaterialTheme.colorScheme.error) },
                        onClick = { menu = false; onDelete() },
                    )
                }
            }
        }
    }
}
