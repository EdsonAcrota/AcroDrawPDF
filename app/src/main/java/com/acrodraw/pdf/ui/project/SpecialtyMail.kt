package com.acrodraw.pdf.ui.project

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.acrodraw.pdf.data.db.PersonEntity
import com.acrodraw.pdf.data.db.SpecialtyEntity

private enum class MailKind(val label: String, val observations: Boolean, val rfis: Boolean) {
    ALL("Todo", true, true), OBS("Observaciones", true, false), RFI("RFI", false, true)
}

/** true si [folderId] es [rootId] o una subcarpeta suya. */
private fun underFolder(folderId: String?, rootId: String, byId: Map<String, SpecialtyEntity>): Boolean {
    var id = folderId
    var guard = 0
    while (id != null && guard++ < 50) {
        if (id == rootId) return true
        id = byId[id]?.parentId
    }
    return false
}

/**
 * Enviar por correo las observaciones y/o RFI de una especialidad a su equipo.
 * [folders] son todas las carpetas del proyecto; se eligen las de primer nivel.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SpecialtyMailDialog(
    folders: List<SpecialtyEntity>,
    people: List<PersonEntity>,
    onDismiss: () -> Unit,
    onSend: (specialty: SpecialtyEntity, observations: Boolean, rfis: Boolean, pendingOnly: Boolean, to: List<String>) -> Unit,
) {
    val roots = folders.filter { it.parentId == null }
    val byId = remember(folders) { folders.associateBy { it.id } }
    var selected by remember { mutableStateOf(roots.firstOrNull()) }
    var kind by remember { mutableStateOf(MailKind.ALL) }
    var pendingOnly by remember { mutableStateOf(true) }
    var chosen by remember { mutableStateOf(setOf<String>()) }
    var extra by remember { mutableStateOf("") }
    val team = selected?.let { s -> people.filter { it.name.isNotBlank() && underFolder(it.specialtyId, s.id, byId) } }.orEmpty()
    // Al cambiar de especialidad se marcan todos los de su equipo que tienen correo.
    LaunchedEffect(selected?.id) { chosen = team.filter { it.email.isNotBlank() }.map { it.id }.toSet() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Enviar por especialidad") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (roots.isEmpty()) {
                    Text("El proyecto no tiene especialidades todavía.")
                    return@Column
                }
                Text("Especialidad", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    roots.forEach { s -> FilterChip(selected = selected?.id == s.id, onClick = { selected = s }, label = { Text(s.name) }) }
                }
                Text("Qué enviar", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MailKind.entries.forEach { k -> FilterChip(selected = kind == k, onClick = { kind = k }, label = { Text(k.label) }) }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = pendingOnly, onClick = { pendingOnly = true }, label = { Text("Solo pendientes") })
                    FilterChip(selected = !pendingOnly, onClick = { pendingOnly = false }, label = { Text("Todas") })
                }
                Text("Para", style = MaterialTheme.typography.labelLarge)
                if (team.isEmpty()) {
                    Text(
                        "No hay responsables de esta especialidad en el catálogo. Escribe los correos abajo.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                team.forEach { p ->
                    val enabled = p.email.isNotBlank()
                    Row(
                        Modifier.fillMaxWidth().clickable(enabled = enabled) {
                            chosen = if (p.id in chosen) chosen - p.id else chosen + p.id
                        },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = p.id in chosen, onCheckedChange = null, enabled = enabled, modifier = Modifier.padding(end = 8.dp))
                        Column {
                            Text(p.name)
                            Text(
                                p.email.ifBlank { "Sin correo (agrégalo en Responsables)" },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = extra,
                    onValueChange = { extra = it },
                    label = { Text("Otros correos (separados por coma)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = selected != null,
                onClick = {
                    val s = selected ?: return@TextButton
                    val to = team.filter { it.id in chosen }.map { it.email.trim() } +
                        extra.split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }
                    onSend(s, kind.observations, kind.rfis, pendingOnly, to.distinct())
                },
            ) { Text("Preparar correo") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}
