package com.acrodraw.pdf.ui.project

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.acrodraw.pdf.data.db.DocumentEntity
import com.acrodraw.pdf.data.repo.TrashRepository
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.TimeUnit

/** Planos borrados del proyecto; cada uno se puede restaurar con todas sus observaciones. */
@Composable
fun TrashDialog(deleted: List<DocumentEntity>, onRestore: (DocumentEntity) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Papelera") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Lo borrado se guarda ${TrashRepository.KEEP_DAYS} días y luego se elimina definitivamente.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (deleted.isEmpty()) {
                    Text("No hay planos borrados.", modifier = Modifier.padding(vertical = 16.dp))
                } else {
                    LazyColumn(Modifier.heightIn(max = 400.dp)) {
                        items(deleted, key = { it.id }) { doc ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(doc.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    doc.deletedAt?.let { at ->
                                        val left = TrashRepository.KEEP_DAYS - TimeUnit.MILLISECONDS.toDays(System.currentTimeMillis() - at)
                                        Text(
                                            "Borrado el ${DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(at))} · quedan ${left.coerceAtLeast(0)} días",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                TextButton(onClick = { onRestore(doc) }) { Text("Restaurar") }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cerrar") } },
    )
}
