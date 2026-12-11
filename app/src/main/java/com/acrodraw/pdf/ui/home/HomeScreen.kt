package com.acrodraw.pdf.ui.home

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudOff
import com.acrodraw.pdf.ui.account.AccountDialog
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.acrodraw.pdf.data.db.PinStatus
import com.acrodraw.pdf.ui.components.DocumentThumbnail
import com.acrodraw.pdf.ui.components.EmptyState
import com.acrodraw.pdf.ui.components.StatusCounts

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(onOpenProject: (String) -> Unit, viewModel: HomeViewModel = hiltViewModel()) {
    val projects by viewModel.projects.collectAsStateWithLifecycle()
    var creating by rememberSaveable { mutableStateOf(false) }
    var listMode by rememberSaveable { mutableStateOf(false) }
    var showAccount by rememberSaveable { mutableStateOf(false) }
    val account by viewModel.account.collectAsStateWithLifecycle()
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    if (showAccount) AccountDialog(onDismiss = { showAccount = false })

    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text("Proyectos") },
                actions = {
                    IconButton(onClick = { showAccount = true }) {
                        if (account != null) Icon(Icons.Outlined.CloudDone, "Cuenta y nube (conectado)")
                        else Icon(Icons.Outlined.CloudOff, "Cuenta y nube")
                    }
                    IconButton(onClick = { listMode = !listMode }) {
                        if (listMode) Icon(Icons.Outlined.GridView, "Ver como vista previa")
                        else Icon(Icons.AutoMirrored.Outlined.ViewList, "Ver como lista")
                    }
                },
                scrollBehavior = scroll,
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { creating = true },
                icon = { Icon(Icons.Outlined.Add, null) },
                text = { Text("Nuevo proyecto") },
            )
        },
    ) { padding ->
        val list = projects
        when {
            list == null -> Box(Modifier.fillMaxSize().padding(padding), Alignment.Center) { CircularProgressIndicator() }
            list.isEmpty() -> Box(Modifier.fillMaxSize().padding(padding), Alignment.Center) {
                EmptyState(
                    Icons.Outlined.FolderOpen,
                    "Aún no tienes proyectos",
                    "Crea un proyecto por obra o cliente y luego importa sus planos en PDF.",
                )
            }
            else -> LazyVerticalGrid(
                columns = if (listMode) GridCells.Fixed(1) else GridCells.Adaptive(minSize = 300.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp, bottom = 96.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                items(list, key = { it.project.id }) { summary ->
                    if (listMode) ProjectRow(summary, onClick = { onOpenProject(summary.project.id) })
                    else ProjectCard(summary, onClick = { onOpenProject(summary.project.id) })
                }
            }
        }
    }

    if (creating) {
        NewProjectDialog(
            onDismiss = { creating = false },
            onCreate = { name, client ->
                creating = false
                viewModel.createProject(name, client, onOpenProject)
            },
        )
    }
}

@Composable
private fun NewProjectDialog(onDismiss: () -> Unit, onCreate: (String, String) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var client by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Nuevo proyecto") },
        text = {
            Column {
                OutlinedTextField(
                    name, { name = it },
                    label = { Text("Nombre de la obra") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    client, { client = it },
                    label = { Text("Cliente (opcional)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onCreate(name, client) }, enabled = name.isNotBlank()) { Text("Crear") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

@Composable
private fun ProjectCard(summary: ProjectSummary, onClick: () -> Unit) {
    val counts = summary.statusCounts
    val active = counts.filterKeys { it != PinStatus.DISMISSED }.values.sum()
    val resolved = counts[PinStatus.RESOLVED] ?: 0
    ElevatedCard(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        DocumentThumbnail(
            summary.coverDocumentId,
            Modifier.fillMaxWidth().aspectRatio(16f / 7f).clip(MaterialTheme.shapes.medium),
        )
        Column(Modifier.padding(16.dp)) {
            Text(summary.project.name, style = MaterialTheme.typography.titleMedium)
            if (summary.project.client.isNotBlank()) {
                Text(summary.project.client, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Description, null, Modifier.padding(end = 4.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    if (summary.documentCount == 1) "1 plano" else "${summary.documentCount} planos",
                    style = MaterialTheme.typography.labelMedium,
                )
                Spacer(Modifier.width(16.dp))
                StatusCounts(counts)
            }
            if (active > 0) {
                Spacer(Modifier.height(12.dp))
                LinearProgressIndicator(progress = { resolved.toFloat() / active }, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(4.dp))
                Text(
                    "$resolved de $active observaciones resueltas",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ProjectRow(summary: ProjectSummary, onClick: () -> Unit) {
    OutlinedCard(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            DocumentThumbnail(summary.coverDocumentId, Modifier.size(width = 72.dp, height = 52.dp).clip(MaterialTheme.shapes.small))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(summary.project.name, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                Text(
                    listOf(summary.project.client, if (summary.documentCount == 1) "1 plano" else "${summary.documentCount} planos")
                        .filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            StatusCounts(summary.statusCounts)
        }
    }
}
