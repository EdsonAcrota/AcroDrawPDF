package com.acrodraw.pdf.ui.project

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.acrodraw.pdf.data.db.CustomFieldEntity
import com.acrodraw.pdf.data.db.FieldType

fun FieldType.label() = when (this) {
    FieldType.TEXT -> "Texto"
    FieldType.NUMBER -> "Número"
    FieldType.DATE -> "Fecha"
    FieldType.CHOICE -> "Lista de opciones"
    FieldType.BOOLEAN -> "Sí / No"
}

/** Lista de campos adicionales del proyecto, con alta, edición y borrado. */
@Composable
fun FieldsDialog(
    fields: List<CustomFieldEntity>,
    onSave: (CustomFieldEntity?, String, FieldType, String) -> Unit,
    onDelete: (CustomFieldEntity) -> Unit,
    onDismiss: () -> Unit,
) {
    var editing by remember { mutableStateOf<CustomFieldEntity?>(null) }
    var creating by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<CustomFieldEntity?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Campos adicionales") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                Text(
                    "Aparecen en cada observación del proyecto, en el informe y en el Excel.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                if (fields.isEmpty()) {
                    Text("Todavía no hay campos.", Modifier.padding(vertical = 12.dp), style = MaterialTheme.typography.bodyMedium)
                }
                fields.forEach { f ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(f.name, style = MaterialTheme.typography.bodyLarge)
                            Text(f.type.label(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { editing = f }) { Icon(Icons.Outlined.Edit, "Editar ${f.name}") }
                        IconButton(onClick = { confirmDelete = f }) { Icon(Icons.Outlined.Delete, "Eliminar ${f.name}") }
                    }
                    HorizontalDivider()
                }
                TextButton(onClick = { creating = true }, modifier = Modifier.padding(top = 8.dp)) {
                    Icon(Icons.Outlined.Add, null)
                    Text("Añadir campo", Modifier.padding(start = 8.dp))
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Listo") } },
    )

    if (creating || editing != null) {
        FieldEditDialog(
            existing = editing,
            onDismiss = { creating = false; editing = null },
            onSave = { name, type, options ->
                onSave(editing, name, type, options)
                creating = false
                editing = null
            },
        )
    }
    confirmDelete?.let { f ->
        ConfirmDialog(
            title = "¿Eliminar «${f.name}»?",
            message = "Se borrará este campo y lo que se haya escrito en él en todas las observaciones.",
            confirm = "Eliminar",
            onDismiss = { confirmDelete = null },
            onConfirm = { onDelete(f); confirmDelete = null },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FieldEditDialog(existing: CustomFieldEntity?, onDismiss: () -> Unit, onSave: (String, FieldType, String) -> Unit) {
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var type by remember { mutableStateOf(existing?.type ?: FieldType.TEXT) }
    var options by remember { mutableStateOf(existing?.options.orEmpty()) }
    val valid = name.isNotBlank() && (type != FieldType.CHOICE || options.isNotBlank())
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "Nuevo campo" else "Editar campo") },
        text = {
            Column {
                OutlinedTextField(
                    name, { name = it },
                    label = { Text("Nombre") },
                    placeholder = { Text("Ej. Partida, Contratista") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                Text("Tipo", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FieldType.entries.forEach { t ->
                        FilterChip(selected = type == t, onClick = { type = t }, label = { Text(t.label()) })
                    }
                }
                if (type == FieldType.CHOICE) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        options, { options = it },
                        label = { Text("Opciones, una por línea") },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(name, type, options) }, enabled = valid) { Text("Guardar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}
