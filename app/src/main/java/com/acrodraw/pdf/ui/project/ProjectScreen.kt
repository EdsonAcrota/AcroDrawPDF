package com.acrodraw.pdf.ui.project

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.acrodraw.pdf.ui.components.SamplePlanCanvas
import com.acrodraw.pdf.ui.components.StatusCounts
import com.acrodraw.pdf.ui.sample.SampleData
import com.acrodraw.pdf.ui.sample.SampleDocument

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectScreen(projectId: String, onBack: () -> Unit, onOpenDocument: (String) -> Unit) {
    val project = SampleData.project(projectId)
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(project.name, style = MaterialTheme.typography.titleLarge)
                        Text(project.client, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Atrás") } },
                actions = {
                    IconButton(onClick = {}) { Icon(Icons.Outlined.Tune, "Campos y categorías") }
                    IconButton(onClick = {}) { Icon(Icons.Outlined.FileDownload, "Exportar informe") }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = {},
                icon = { Icon(Icons.Outlined.PictureAsPdf, null) },
                text = { Text("Importar PDF") },
            )
        },
    ) { padding ->
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 220.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp, bottom = 96.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            items(project.documents, key = { it.id }) { doc ->
                DocumentCard(doc, onClick = { onOpenDocument(doc.id) })
            }
        }
    }
}

@Composable
private fun DocumentCard(doc: SampleDocument, onClick: () -> Unit) {
    ElevatedCard(onClick = onClick) {
        SamplePlanCanvas(Modifier.fillMaxWidth().aspectRatio(1.414f), variant = if (doc.pins.isEmpty()) 1 else 0)
        Column(Modifier.padding(12.dp)) {
            Text(doc.name, style = MaterialTheme.typography.titleSmall, maxLines = 2)
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                AssistChip(onClick = {}, label = { Text(doc.revision) })
                Spacer(Modifier.width(8.dp))
                Text("${doc.pageCount} pág.", style = MaterialTheme.typography.labelMedium)
            }
            Spacer(Modifier.height(4.dp))
            if (doc.pins.isEmpty()) {
                Text("Sin observaciones", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                StatusCounts(doc.pins)
            }
        }
    }
}
