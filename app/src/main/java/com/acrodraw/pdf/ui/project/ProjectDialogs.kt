package com.acrodraw.pdf.ui.project

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.acrodraw.pdf.data.db.SpecialtyEntity
import com.acrodraw.pdf.data.pdf.PreparedImport

private val SPECIALTY_COLORS = listOf(
    0xFF1F4E8CL, 0xFF8C3B1FL, 0xFF1F7A8CL, 0xFFC08A00L, 0xFF5B4A8CL,
    0xFF2E7D32L, 0xFFAD1457L, 0xFF6D4C41L, 0xFF455A64L,
)

@Composable
fun TextInputDialog(title: String, initial: String, label: String, confirm: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                text, { text = it },
                label = { Text(label) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = { TextButton(onClick = { onConfirm(text) }, enabled = text.isNotBlank()) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

@Composable
fun ConfirmDialog(title: String, message: String, confirm: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(confirm, color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

/** Árbol de carpetas como opciones (sangradas por nivel), más una opción sin carpeta. */
@Composable
private fun FolderOptions(
    folders: List<Pair<SpecialtyEntity, Int>>,
    selected: String?,
    noneLabel: String,
    onSelect: (String?) -> Unit,
) {
    Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
        (listOf(Triple<String?, SpecialtyEntity?, Int>(null, null, 0)) + folders.map { (f, d) -> Triple(f.id, f, d) }).forEach { (id, s, depth) ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .selectable(selected = selected == id, onClick = { onSelect(id) }, role = Role.RadioButton)
                    .padding(start = (depth * 20).dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = selected == id, onClick = null)
                Spacer(Modifier.width(8.dp))
                Box(Modifier.size(10.dp).background(s?.let { Color(it.colorArgb) } ?: MaterialTheme.colorScheme.outline, CircleShape))
                Spacer(Modifier.width(8.dp))
                Text(s?.name ?: noneLabel)
            }
        }
    }
}

@Composable
fun FolderPickerDialog(
    title: String,
    folders: List<Pair<SpecialtyEntity, Int>>,
    current: String?,
    noneLabel: String,
    onDismiss: () -> Unit,
    onPick: (String?) -> Unit,
) {
    var selected by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { FolderOptions(folders, selected, noneLabel) { selected = it } },
        confirmButton = { TextButton(onClick = { onPick(selected) }) { Text("Guardar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FolderEditDialog(existing: SpecialtyEntity?, parent: SpecialtyEntity?, onDismiss: () -> Unit, onSave: (String, Long) -> Unit) {
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var color by remember { mutableLongStateOf(existing?.colorArgb ?: parent?.colorArgb ?: SPECIALTY_COLORS.last()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                when {
                    existing != null -> "Editar carpeta"
                    parent != null -> "Nueva carpeta en «${parent.name}»"
                    else -> "Nueva especialidad"
                },
            )
        },
        text = {
            Column {
                OutlinedTextField(
                    name, { name = it },
                    label = { Text("Nombre") },
                    placeholder = { Text(if (parent != null) "Ej. Bloque A" else "Ej. Instalaciones de gas") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(16.dp))
                Text("Color", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SPECIALTY_COLORS.forEach { c ->
                        Box(
                            Modifier
                                .size(36.dp)
                                .background(Color(c), CircleShape)
                                .border(if (c == color) 3.dp else 0.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                .clickable { color = c },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (c == color) Icon(Icons.Outlined.Check, null, tint = Color.White)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(name, color) }, enabled = name.isNotBlank()) { Text("Guardar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

/** Confirmación de importación: especialidad y, si el PDF tiene varias hojas, separarlas. */
@Composable
fun ImportDialog(
    prepared: PreparedImport,
    folders: List<Pair<SpecialtyEntity, Int>>,
    initialSpecialty: String?,
    onDismiss: () -> Unit,
    onImport: (specialtyId: String?, split: Boolean) -> Unit,
) {
    var specialty by remember { mutableStateOf(initialSpecialty) }
    var split by remember { mutableStateOf(prepared.pageCount > 1) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Importar «${prepared.name}»") },
        text = {
            Column {
                Text(
                    if (prepared.pageCount == 1) "1 hoja" else "${prepared.pageCount} hojas",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                prepared.duplicateOf?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Este PDF ya está en el proyecto como «${it.name}». Puedes importarlo otra vez si lo necesitas.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (prepared.pageCount > 1) {
                    Spacer(Modifier.height(16.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Separar cada hoja en un plano", style = MaterialTheme.typography.titleSmall)
                            Text(
                                if (split) "Se crearán ${prepared.pageCount} planos: «${prepared.name} - Hoja 1», …"
                                else "Un solo plano con ${prepared.pageCount} páginas.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Switch(checked = split, onCheckedChange = { split = it })
                    }
                }
                Spacer(Modifier.height(16.dp))
                Text("Carpeta", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                FolderOptions(folders, specialty, "Sin especialidad") { specialty = it }
            }
        },
        confirmButton = { TextButton(onClick = { onImport(specialty, split) }) { Text("Importar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}
