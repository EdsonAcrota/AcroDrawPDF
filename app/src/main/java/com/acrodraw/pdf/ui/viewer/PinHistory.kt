package com.acrodraw.pdf.ui.viewer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.QuestionAnswer
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.acrodraw.pdf.data.db.PersonEntity
import com.acrodraw.pdf.data.db.PinEntity
import com.acrodraw.pdf.data.db.PinEventEntity
import com.acrodraw.pdf.data.db.PinEventType
import com.acrodraw.pdf.data.db.PinStatus
import com.acrodraw.pdf.data.db.SpecialtyEntity
import com.acrodraw.pdf.ui.components.PersonField
import com.acrodraw.pdf.ui.theme.StatusColors
import com.acrodraw.pdf.ui.theme.label
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val WHEN = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")

private fun whenOf(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(WHEN)

private fun PinEventType.icon(): ImageVector = when (this) {
    PinEventType.STATUS -> Icons.Outlined.Flag
    PinEventType.ASSIGNED -> Icons.Outlined.PersonOutline
    PinEventType.FIX -> Icons.Outlined.Build
    PinEventType.ANSWER -> Icons.Outlined.QuestionAnswer
    PinEventType.COMMENT -> Icons.Outlined.ChatBubbleOutline
}

/** Línea de tiempo del pin: creación, cambios, subsanaciones, respuestas y comentarios. */
@Composable
fun PinHistory(
    pin: PinEntity,
    events: List<PinEventEntity>,
    onRegister: () -> Unit,
    onDelete: (PinEventEntity) -> Unit,
) {
    OutlinedButton(onClick = onRegister, modifier = Modifier.fillMaxWidth()) {
        Icon(Icons.Outlined.AddCircleOutline, null)
        Spacer(Modifier.width(8.dp))
        Text(if (pin.isRfi) "Agregar comentario" else "Registrar subsanación o comentario")
    }
    Spacer(Modifier.height(12.dp))
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        events.asReversed().forEach { e -> EventRow(e, pin.isRfi, onDelete = if (e.type == PinEventType.FIX || e.type == PinEventType.COMMENT) ({ onDelete(e) }) else null) }
        HistoryRow(Icons.Outlined.Flag, "Creada", null, whenOf(pin.createdAt), null, null, null)
    }
}

@Composable
private fun EventRow(e: PinEventEntity, rfi: Boolean, onDelete: (() -> Unit)?) {
    val title = when (e.type) {
        PinEventType.STATUS -> "Estado: " + (e.status?.label(rfi) ?: "")
        PinEventType.ASSIGNED -> "Asignada a ${e.text}"
        else -> e.type.label(rfi) + if (e.author.isNotBlank()) " · ${e.author}" else ""
    }
    val body = when (e.type) {
        PinEventType.STATUS, PinEventType.ASSIGNED -> null
        else -> e.text.ifBlank { null }
    }
    val status = if (e.type != PinEventType.STATUS) e.status else null
    HistoryRow(e.type.icon(), title, body, whenOf(e.createdAt), status, rfi, onDelete)
}

@Composable
private fun HistoryRow(icon: ImageVector, title: String, body: String?, time: String, status: PinStatus?, rfi: Boolean?, onDelete: (() -> Unit)?) {
    Row(verticalAlignment = Alignment.Top) {
        Box(Modifier.size(32.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape), Alignment.Center) {
            Icon(icon, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(time, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (body != null) Text(body, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodyMedium)
            if (status != null) {
                val c = StatusColors.of(status)
                Text(
                    "Pasó a " + status.label(rfi == true),
                    Modifier.padding(top = 4.dp).background(c.copy(alpha = 0.16f), MaterialTheme.shapes.small).padding(horizontal = 8.dp, vertical = 2.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        if (onDelete != null) {
            IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Outlined.Close, "Quitar del historial", Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Registrar una subsanación (quién la hizo y qué hizo) o un comentario. */
@Composable
fun EventDialog(
    pin: PinEntity,
    people: List<PersonEntity>,
    specialties: List<SpecialtyEntity>,
    preferredSpecialty: String?,
    onAddPerson: (String) -> Unit,
    onDismiss: () -> Unit,
    onSave: (type: PinEventType, text: String, author: String, newStatus: PinStatus?) -> Unit,
) {
    val rfi = pin.isRfi
    var type by remember { mutableStateOf(if (rfi) PinEventType.COMMENT else PinEventType.FIX) }
    var author by remember { mutableStateOf(if (rfi) "" else pin.assignee) }
    var text by remember { mutableStateOf("") }
    val closes = !rfi && type == PinEventType.FIX
    var close by remember { mutableStateOf(true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (rfi) "Comentario" else "Registrar en el historial") },
        text = {
            Column {
                if (!rfi) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = type == PinEventType.FIX, onClick = { type = PinEventType.FIX }, label = { Text("Subsanación") })
                        FilterChip(selected = type == PinEventType.COMMENT, onClick = { type = PinEventType.COMMENT }, label = { Text("Comentario") })
                    }
                    Spacer(Modifier.height(8.dp))
                }
                PersonField(
                    value = author,
                    onValueChange = { author = it },
                    people = people,
                    specialties = specialties,
                    label = if (type == PinEventType.FIX) "Quién la realizó" else "Quién comenta",
                    preferredSpecialty = preferredSpecialty,
                    onAddToCatalog = onAddPerson,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text(if (type == PinEventType.FIX) "Qué se hizo" else "Comentario") },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (closes && pin.status != PinStatus.RESOLVED) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = close, onCheckedChange = { close = it })
                        Text("Marcar la observación como ${PinStatus.RESOLVED.label().lowercase()}")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(type, text, author, if (closes && close) PinStatus.RESOLVED else null) },
                enabled = text.isNotBlank(),
            ) { Text("Guardar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}
