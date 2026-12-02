package com.acrodraw.pdf.ui.viewer

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.QuestionAnswer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.acrodraw.pdf.data.db.AttachmentEntity
import com.acrodraw.pdf.data.db.PersonEntity
import com.acrodraw.pdf.data.db.PinEntity
import com.acrodraw.pdf.data.db.PinEventEntity
import com.acrodraw.pdf.data.db.PinEventType
import com.acrodraw.pdf.data.db.PinStatus
import com.acrodraw.pdf.data.db.SpecialtyEntity
import com.acrodraw.pdf.data.repo.PendingAttachment
import com.acrodraw.pdf.ui.components.DictationButton
import com.acrodraw.pdf.ui.components.PersonField
import com.acrodraw.pdf.ui.components.appendDictation
import com.acrodraw.pdf.ui.theme.StatusColors
import com.acrodraw.pdf.ui.theme.label
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val WHEN = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")

private fun whenOf(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(WHEN)

/** Rojo de la observación o pregunta; verde de la respuesta o subsanación. */
val AskColor = Color(0xFFC0392B)
val FixColor = Color(0xFF23824A)

/**
 * Recuadro con barra de color a la izquierda y título en mayúsculas: separa a simple vista
 * lo observado (rojo) de lo respondido o subsanado (verde).
 */
@Composable
fun BlockCard(title: String, color: Color, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    // La barra izquierda se pinta con drawBehind: sin medidas intrínsecas, porque el contenido
    // puede tener listas perezosas (LazyRow de fotos) que no las admiten.
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(topEnd = 12.dp, bottomEnd = 12.dp))
            .background(color.copy(alpha = 0.07f))
            .drawBehind { drawRect(color, size = Size(4.dp.toPx(), size.height)) }
            .padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 12.dp),
    ) {
        Text(title.uppercase(), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = color)
        Spacer(Modifier.height(6.dp))
        content()
    }
}

private fun PinEventType.icon(): ImageVector = when (this) {
    PinEventType.STATUS -> Icons.Outlined.Flag
    PinEventType.ASSIGNED -> Icons.Outlined.PersonOutline
    PinEventType.FIX -> Icons.Outlined.Build
    PinEventType.ANSWER -> Icons.Outlined.QuestionAnswer
    PinEventType.COMMENT -> Icons.Outlined.ChatBubbleOutline
}

/** Abre un adjunto con la app que corresponda (visor de fotos, PDF, Excel…). */
fun openAttachment(context: Context, a: AttachmentEntity) {
    runCatching {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", File(a.filePath))
        context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, a.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }.onFailure {
        val msg = if (it is ActivityNotFoundException) "No hay una app para abrir ${a.name}." else "No se pudo abrir ${a.name}."
        Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
    }
}

@Composable
private fun Thumb(path: String?, modifier: Modifier) {
    val image by produceState<ImageBitmap?>(null, path) {
        value = withContext(Dispatchers.IO) { path?.let { runCatching { BitmapFactory.decodeFile(it)?.asImageBitmap() }.getOrNull() } }
    }
    Box(modifier.background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
        image?.let { Image(it, null, Modifier.fillMaxWidth().fillMaxHeight(), contentScale = ContentScale.Crop) }
    }
}

/** Fotos y archivos de un evento: miniaturas y fichas que se abren al tocarlas. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AttachmentStrip(list: List<AttachmentEntity>) {
    if (list.isEmpty()) return
    val context = LocalContext.current
    Spacer(Modifier.height(6.dp))
    val pics = list.filter { it.isPhoto }
    if (pics.isNotEmpty()) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            pics.forEach { a ->
                Thumb(a.thumbnailPath ?: a.filePath, Modifier.size(84.dp).clip(MaterialTheme.shapes.small).clickable { openAttachment(context, a) })
            }
        }
    }
    val files = list.filter { !it.isPhoto }
    if (files.isNotEmpty()) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            files.forEach { a ->
                AssistChip(onClick = { openAttachment(context, a) }, label = { Text(a.name, maxLines = 1) }, leadingIcon = { Icon(Icons.Outlined.Description, null, Modifier.size(18.dp)) })
            }
        }
    }
}

/** Subsanaciones en recuadros verdes, la más reciente arriba. */
@Composable
fun FixList(
    pin: PinEntity,
    fixes: List<PinEventEntity>,
    attachments: Map<String, List<AttachmentEntity>>,
    onRegister: () -> Unit,
    onDelete: (PinEventEntity) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (fixes.isEmpty()) {
            Text(
                "Todavía no se registra la subsanación. Aquí va quién la hizo, qué hizo y sus fotos o archivos.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        fixes.asReversed().forEachIndexed { i, e ->
            if (i > 0) HorizontalDivider(color = FixColor.copy(alpha = 0.25f))
            Column {
                Row(verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            whenOf(e.createdAt) + if (e.author.isNotBlank()) " · ${e.author}" else "",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (e.text.isNotBlank()) Text(e.text, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodyMedium)
                        e.status?.let { StatusTag(it, pin.isRfi) }
                    }
                    IconButton(onClick = { onDelete(e) }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Outlined.Close, "Quitar subsanación", Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                AttachmentStrip(attachments[e.id].orEmpty())
            }
        }
        OutlinedButton(onClick = onRegister, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Outlined.AddCircleOutline, null)
            Spacer(Modifier.width(8.dp))
            Text("Registrar subsanación")
        }
    }
}

@Composable
private fun StatusTag(status: PinStatus, rfi: Boolean) {
    val c = StatusColors.of(status)
    Text(
        "Quedó " + status.label(rfi).lowercase(),
        Modifier.padding(top = 4.dp).background(c.copy(alpha = 0.16f), MaterialTheme.shapes.small).padding(horizontal = 8.dp, vertical = 2.dp),
        style = MaterialTheme.typography.labelMedium,
    )
}

/** Línea de tiempo del pin: creación, cambios, respuestas y comentarios (las subsanaciones van aparte). */
@Composable
fun PinHistory(
    pin: PinEntity,
    events: List<PinEventEntity>,
    attachments: Map<String, List<AttachmentEntity>>,
    onComment: () -> Unit,
    onDelete: (PinEventEntity) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        events.filter { it.type != PinEventType.FIX }.asReversed().forEach { e ->
            EventRow(e, pin.isRfi, attachments[e.id].orEmpty(), onDelete = if (e.type == PinEventType.COMMENT) ({ onDelete(e) }) else null)
        }
        HistoryRow(Icons.Outlined.Flag, "Creada", null, whenOf(pin.createdAt), null, false, emptyList(), null)
        TextButton(onClick = onComment) {
            Icon(Icons.Outlined.ChatBubbleOutline, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Agregar comentario")
        }
    }
}

@Composable
private fun EventRow(e: PinEventEntity, rfi: Boolean, files: List<AttachmentEntity>, onDelete: (() -> Unit)?) {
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
    HistoryRow(e.type.icon(), title, body, whenOf(e.createdAt), status, rfi, files, onDelete)
}

@Composable
private fun HistoryRow(icon: ImageVector, title: String, body: String?, time: String, status: PinStatus?, rfi: Boolean, files: List<AttachmentEntity>, onDelete: (() -> Unit)?) {
    Row(verticalAlignment = Alignment.Top) {
        Box(Modifier.size(30.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape), Alignment.Center) {
            Icon(icon, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(time, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (body != null) Text(body, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodyMedium)
            if (status != null) StatusTag(status, rfi)
            AttachmentStrip(files)
        }
        if (onDelete != null) {
            IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Outlined.Close, "Quitar del historial", Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Registrar una subsanación (quién la hizo, qué hizo, fotos y archivos) o un comentario. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EventDialog(
    pin: PinEntity,
    type: PinEventType,
    people: List<PersonEntity>,
    specialties: List<SpecialtyEntity>,
    preferredSpecialty: String?,
    newCameraTarget: () -> Pair<File, Uri>,
    nameOf: (Uri) -> String,
    onAddPerson: (String) -> Unit,
    onDismiss: () -> Unit,
    onSave: (text: String, author: String, newStatus: PinStatus?, files: List<PendingAttachment>) -> Unit,
) {
    val fix = type == PinEventType.FIX
    var author by remember { mutableStateOf(if (fix) pin.assignee else "") }
    var text by remember { mutableStateOf("") }
    var close by remember { mutableStateOf(true) }
    val pending = remember { mutableStateListOf<PendingAttachment>() }
    var cameraFile by remember { mutableStateOf<File?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = cameraFile
        if (ok && f != null) pending += PendingAttachment(Uri.fromFile(f), true, "foto_${pending.count { it.isPhoto } + 1}.jpg", f) else f?.delete()
        cameraFile = null
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(10)) { uris ->
        uris.forEach { pending += PendingAttachment(it, true, nameOf(it)) }
    }
    val document = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        uris.forEach { pending += PendingAttachment(it, false, nameOf(it)) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (fix) "Registrar subsanación" else "Comentario") },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
                PersonField(
                    value = author,
                    onValueChange = { author = it },
                    people = people,
                    specialties = specialties,
                    label = if (fix) "Quién la realizó" else "Quién comenta",
                    preferredSpecialty = preferredSpecialty,
                    onAddToCatalog = onAddPerson,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text(if (fix) "Qué se hizo" else "Comentario") },
                    trailingIcon = { DictationButton { text = appendDictation(text, it) } },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    TextButton(onClick = {
                        val (file, uri) = newCameraTarget()
                        cameraFile = file
                        camera.launch(uri)
                    }) { Icon(Icons.Outlined.PhotoCamera, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("Foto") }
                    TextButton(onClick = { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                        Icon(Icons.Outlined.PhotoLibrary, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("Galería")
                    }
                    TextButton(onClick = { document.launch(arrayOf("*/*")) }) {
                        Icon(Icons.Outlined.AttachFile, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("Archivo")
                    }
                }
                if (pending.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        pending.toList().forEach { item ->
                            InputChip(
                                selected = false,
                                onClick = { pending.remove(item); item.cleanup?.delete() },
                                label = { Text(item.name, maxLines = 1) },
                                leadingIcon = { Icon(if (item.isPhoto) Icons.Outlined.PhotoCamera else Icons.Outlined.Description, null, Modifier.size(18.dp)) },
                                trailingIcon = { Icon(Icons.Outlined.Close, "Quitar", Modifier.size(16.dp)) },
                            )
                        }
                    }
                }
                if (fix && pin.status != PinStatus.RESOLVED) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = close, onCheckedChange = { close = it })
                        Text("Marcar como ${PinStatus.RESOLVED.label(pin.isRfi).lowercase()}")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(text, author, if (fix && close && pin.status != PinStatus.RESOLVED) PinStatus.RESOLVED else null, pending.toList()) },
                enabled = text.isNotBlank() || pending.isNotEmpty(),
            ) { Text("Guardar") }
        },
        dismissButton = {
            TextButton(onClick = { pending.forEach { it.cleanup?.delete() }; onDismiss() }) { Text("Cancelar") }
        },
    )
}
