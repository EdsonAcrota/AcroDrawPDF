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
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.UnfoldLess
import androidx.compose.material.icons.outlined.UnfoldMore
import androidx.compose.material.icons.automirrored.outlined.ViewList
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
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
    data class EditFolder(val folder: SpecialtyEntity?, val parent: SpecialtyEntity?) : ProjectDialog
    data class MoveFolder(val folder: SpecialtyEntity) : ProjectDialog
    data class DeleteFolder(val folder: SpecialtyEntity) : ProjectDialog
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectScreen(onBack: () -> Unit, onOpenDocument: (String) -> Unit, viewModel: ProjectViewModel = hiltViewModel()) {
    val project by viewModel.project.collectAsStateWithLifecycle()
    val tree by viewModel.tree.collectAsStateWithLifecycle()
    val fields by viewModel.fields.collectAsStateWithLifecycle()
    var showFields by remember { mutableStateOf(false) }
    var showPeople by remember { mutableStateOf(false) }
    var showTrash by remember { mutableStateOf(false) }
    var showSpecialtyMail by remember { mutableStateOf(false) }
    val people by viewModel.people.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val pending by viewModel.pending.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var collapsed by remember { mutableStateOf(setOf<String>()) }
    var listMode by rememberSaveable { mutableStateOf(true) }
    val roots = tree.orEmpty()
    val allFolders = remember(roots) { flattenFolders(roots) }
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
    val exporting by viewModel.exporting.collectAsStateWithLifecycle()
    var showExport by remember { mutableStateOf(false) }
    val context = LocalContext.current
    LaunchedEffect(Unit) { viewModel.exported.collect { (file, kind) -> shareExport(context, file, kind) } }
    LaunchedEffect(Unit) { viewModel.mail.collect { m -> sendMail(context, m.file, m.to, m.subject, m.body) } }
    if (showExport) ExportDialog(onDismiss = { showExport = false }, onExport = { showExport = false; viewModel.export(it) })
    exporting?.let { ExportProgressDialog(it) }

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
                        IconButton(onClick = { listMode = !listMode }) {
                            if (listMode) Icon(Icons.Outlined.GridView, "Ver como vista previa")
                            else Icon(Icons.AutoMirrored.Outlined.ViewList, "Ver como lista")
                        }
                        val anyOpen = allFolders.any { it.first.id !in collapsed }
                        IconButton(onClick = {
                            collapsed = if (anyOpen) allFolders.map { it.first.id }.toSet() + NO_SPECIALTY else emptySet()
                        }) {
                            if (anyOpen) Icon(Icons.Outlined.UnfoldLess, "Contraer todo")
                            else Icon(Icons.Outlined.UnfoldMore, "Expandir todo")
                        }
                        IconButton(onClick = { dialog = ProjectDialog.EditFolder(null, null) }) {
                            Icon(Icons.Outlined.CreateNewFolder, "Nueva especialidad")
                        }
                        IconButton(onClick = { showExport = true }) {
                            Icon(Icons.Outlined.IosShare, "Exportar informe")
                        }
                        Box {
                            var more by remember { mutableStateOf(false) }
                            IconButton(onClick = { more = true }) { Icon(Icons.Outlined.MoreVert, "Más opciones") }
                            DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                                DropdownMenuItem(
                                    text = { Text("Responsables") },
                                    leadingIcon = { Icon(Icons.Outlined.Groups, null) },
                                    onClick = { more = false; showPeople = true },
                                )
                                DropdownMenuItem(
                                    text = { Text("Enviar por especialidad") },
                                    leadingIcon = { Icon(Icons.Outlined.Email, null) },
                                    onClick = { more = false; showSpecialtyMail = true },
                                )
                                DropdownMenuItem(
                                    text = { Text("Campos adicionales") },
                                    leadingIcon = { Icon(Icons.Outlined.Tune, null) },
                                    onClick = { more = false; showFields = true },
                                )
                                DropdownMenuItem(
                                    text = { Text("Papelera") },
                                    leadingIcon = { Icon(Icons.Outlined.Delete, null) },
                                    onClick = { more = false; showTrash = true },
                                )
                            }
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
        if (tree == null) {
            Box(Modifier.fillMaxSize().padding(padding), Alignment.Center) { CircularProgressIndicator() }
        } else LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 200.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp, bottom = 96.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(if (listMode) 4.dp else 12.dp),
        ) {
            flattenTree(roots, collapsed).forEach { row ->
                when (row) {
                    is TreeRow.Folder -> item(key = "f-${row.node.key}", span = { GridItemSpan(maxLineSpan) }) {
                        val f = row.node.folder
                        FolderHeader(
                            node = row.node,
                            depth = row.depth,
                            open = row.open,
                            onToggle = { collapsed = if (row.open) collapsed + row.node.key else collapsed - row.node.key },
                            onImport = { pickPdf(f?.id) },
                            onAddChild = f?.let { { dialog = ProjectDialog.EditFolder(null, it) } },
                            onEdit = f?.let { { dialog = ProjectDialog.EditFolder(it, null) } },
                            onMove = f?.let { { dialog = ProjectDialog.MoveFolder(it) } },
                            onDelete = f?.let { { dialog = ProjectDialog.DeleteFolder(it) } },
                        )
                    }
                    is TreeRow.Empty -> item(key = "e-${row.folderKey}", span = { GridItemSpan(maxLineSpan) }) {
                        Text(
                            "Carpeta vacía. Importa un PDF aquí o crea una subcarpeta desde su menú.",
                            Modifier.padding(start = (row.depth * 20 + 12).dp, bottom = 4.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    is TreeRow.Document -> {
                        val doc = row.summary.document
                        val actions = DocActions(
                            open = { onOpenDocument(doc.id) },
                            rename = { dialog = ProjectDialog.Rename(doc) },
                            move = { dialog = ProjectDialog.Move(doc) },
                            delete = { dialog = ProjectDialog.Delete(doc) },
                        )
                        if (listMode) {
                            item(key = doc.id, span = { GridItemSpan(maxLineSpan) }) { DocumentRow(row.summary, row.depth, actions) }
                        } else {
                            item(key = doc.id) { DocumentCard(row.summary, actions) }
                        }
                    }
                }
            }
        }
    }

    if (showSpecialtyMail) {
        SpecialtyMailDialog(
            folders = allFolders.map { it.first },
            people = people,
            onDismiss = { showSpecialtyMail = false },
            onSend = { s, obs, rfi, pending, to -> showSpecialtyMail = false; viewModel.mailSpecialty(s, obs, rfi, pending, to) },
        )
    }

    if (showTrash) {
        val deleted by viewModel.deletedDocuments.collectAsStateWithLifecycle()
        TrashDialog(deleted = deleted, onRestore = viewModel::restore, onDismiss = { showTrash = false })
    }

    if (showPeople) {
        PeopleTable(
            people = people,
            specialties = allFolders.map { it.first }.filter { it.parentId == null },
            onSave = viewModel::savePerson,
            onAdd = viewModel::addEmptyPerson,
            onDelete = viewModel::deletePerson,
            onMail = viewModel::mailPerson,
            onDismiss = { showPeople = false },
        )
    }

    if (showFields) {
        FieldsDialog(
            fields = fields,
            onSave = viewModel::saveField,
            onDelete = viewModel::deleteField,
            onDismiss = { showFields = false },
        )
    }

    pending?.let { prepared ->
        ImportDialog(
            prepared = prepared,
            folders = allFolders,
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
        is ProjectDialog.Move -> FolderPickerDialog(
            title = "Mover «${d.doc.name}» a", folders = allFolders, current = d.doc.specialtyId, noneLabel = "Sin especialidad",
            onDismiss = { dialog = null },
            onPick = { viewModel.setSpecialty(d.doc, it); dialog = null },
        )
        is ProjectDialog.Delete -> ConfirmDialog(
            title = "¿Eliminar plano?",
            message = "«${d.doc.name}» y sus observaciones irán a la papelera. Podrás restaurarlo durante 30 días desde ⋮ > Papelera.",
            confirm = "Eliminar",
            onDismiss = { dialog = null },
            onConfirm = { viewModel.delete(d.doc); dialog = null },
        )
        is ProjectDialog.EditFolder -> FolderEditDialog(
            existing = d.folder,
            parent = d.parent,
            onDismiss = { dialog = null },
            onSave = { name, color ->
                viewModel.saveFolder(d.folder, d.parent, name, color)
                d.parent?.let { collapsed = collapsed - it.id } // muestra la nueva subcarpeta
                dialog = null
            },
        )
        is ProjectDialog.MoveFolder -> {
            val blocked = descendantsOf(roots, d.folder.id)
            FolderPickerDialog(
                title = "Mover «${d.folder.name}» dentro de",
                folders = allFolders.filter { it.first.id !in blocked },
                current = d.folder.parentId,
                noneLabel = "Primer nivel (especialidad)",
                onDismiss = { dialog = null },
                onPick = { viewModel.moveFolder(d.folder, it); dialog = null },
            )
        }
        is ProjectDialog.DeleteFolder -> ConfirmDialog(
            title = "¿Eliminar «${d.folder.name}»?",
            message = "Sus planos y subcarpetas no se borran: pasan a la carpeta de arriba.",
            confirm = "Eliminar",
            onDismiss = { dialog = null },
            onConfirm = { viewModel.deleteFolder(d.folder); dialog = null },
        )
        null -> Unit
    }
}

/** Acciones del menú de un plano. */
private class DocActions(val open: () -> Unit, val rename: () -> Unit, val move: () -> Unit, val delete: () -> Unit)

@Composable
private fun FolderHeader(
    node: FolderNode,
    depth: Int,
    open: Boolean,
    onToggle: () -> Unit,
    onImport: () -> Unit,
    onAddChild: (() -> Unit)?,
    onEdit: (() -> Unit)?,
    onMove: (() -> Unit)?,
    onDelete: (() -> Unit)?,
) {
    val rotation by animateFloatAsState(if (open) 0f else -90f, label = "chevron")
    var menu by remember { mutableStateOf(false) }
    val color = node.folder?.let { Color(it.colorArgb) } ?: MaterialTheme.colorScheme.outline
    val total = node.totalDocuments
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = if (depth == 0) MaterialTheme.colorScheme.surfaceContainerLow else Color.Transparent,
        modifier = Modifier.fillMaxWidth().padding(start = (depth * 20).dp, top = if (depth == 0) 8.dp else 0.dp),
    ) {
        Row(
            Modifier.clickable(onClick = onToggle).padding(start = 8.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.ExpandMore, if (open) "Contraer" else "Expandir", Modifier.rotate(rotation))
            Spacer(Modifier.width(8.dp))
            Box(Modifier.size(28.dp).background(color.copy(alpha = 0.15f), CircleShape), contentAlignment = Alignment.Center) {
                Icon(if (open) Icons.Outlined.FolderOpen else Icons.Outlined.Folder, null, Modifier.size(18.dp), tint = color)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    node.folder?.name ?: "Sin especialidad",
                    style = if (depth == 0) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyLarge,
                )
                val parts = listOfNotNull(
                    node.children.size.takeIf { it > 0 }?.let { if (it == 1) "1 carpeta" else "$it carpetas" },
                    when (total) { 0 -> null; 1 -> "1 plano"; else -> "$total planos" },
                )
                Text(
                    parts.joinToString(" · ").ifEmpty { "Vacía" },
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
                    onAddChild?.let {
                        DropdownMenuItem(text = { Text("Nueva subcarpeta") }, leadingIcon = { Icon(Icons.Outlined.CreateNewFolder, null) }, onClick = { menu = false; it() })
                    }
                    onEdit?.let {
                        DropdownMenuItem(text = { Text("Renombrar o cambiar color") }, leadingIcon = { Icon(Icons.Outlined.Edit, null) }, onClick = { menu = false; it() })
                    }
                    onMove?.let {
                        DropdownMenuItem(text = { Text("Mover carpeta") }, leadingIcon = { Icon(Icons.Outlined.DriveFileMove, null) }, onClick = { menu = false; it() })
                    }
                    onDelete?.let {
                        DropdownMenuItem(
                            text = { Text("Eliminar carpeta", color = MaterialTheme.colorScheme.error) },
                            leadingIcon = { Icon(Icons.Outlined.Delete, null, tint = MaterialTheme.colorScheme.error) },
                            onClick = { menu = false; it() },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DocumentMenu(actions: DocActions) {
    var menu by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "Opciones del plano") }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text("Renombrar") }, leadingIcon = { Icon(Icons.Outlined.Edit, null) }, onClick = { menu = false; actions.rename() })
            DropdownMenuItem(text = { Text("Mover a otra carpeta") }, leadingIcon = { Icon(Icons.Outlined.DriveFileMove, null) }, onClick = { menu = false; actions.move() })
            DropdownMenuItem(
                text = { Text("Eliminar", color = MaterialTheme.colorScheme.error) },
                leadingIcon = { Icon(Icons.Outlined.Delete, null, tint = MaterialTheme.colorScheme.error) },
                onClick = { menu = false; actions.delete() },
            )
        }
    }
}

/** Plano en modo lista: miniatura pequeña, nombre y estado, sangrado según el nivel. */
@Composable
private fun DocumentRow(summary: DocumentSummary, depth: Int, actions: DocActions) {
    val doc = summary.document
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = (depth * 20).dp)
            .clip(MaterialTheme.shapes.small)
            .clickable(onClick = actions.open)
            .padding(start = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DocumentThumbnail(doc.id, Modifier.size(width = 64.dp, height = 46.dp).clip(MaterialTheme.shapes.small))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(doc.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (doc.pageCount == 1) "1 pág." else "${doc.pageCount} pág.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (summary.statusCounts.isNotEmpty()) {
                    Spacer(Modifier.width(12.dp))
                    StatusCounts(summary.statusCounts)
                }
            }
        }
        DocumentMenu(actions)
    }
}

@Composable
private fun DocumentCard(summary: DocumentSummary, actions: DocActions) {
    val doc = summary.document
    ElevatedCard(onClick = actions.open) {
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
            DocumentMenu(actions)
        }
    }
}
