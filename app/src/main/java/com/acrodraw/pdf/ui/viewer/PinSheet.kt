package com.acrodraw.pdf.ui.viewer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.acrodraw.pdf.data.db.PinEntity
import com.acrodraw.pdf.data.db.CustomFieldEntity
import com.acrodraw.pdf.data.db.PhotoEntity
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.ui.draw.clip
import java.io.File
import com.acrodraw.pdf.data.db.PinPriority
import com.acrodraw.pdf.data.db.PinStatus
import com.acrodraw.pdf.ui.components.PinMarker
import com.acrodraw.pdf.ui.theme.StatusColors
import com.acrodraw.pdf.ui.theme.label
import com.acrodraw.pdf.data.db.code
import com.acrodraw.pdf.data.db.PersonEntity
import com.acrodraw.pdf.data.db.PinEventEntity
import com.acrodraw.pdf.data.db.PinEventType
import com.acrodraw.pdf.data.db.SpecialtyEntity
import com.acrodraw.pdf.ui.components.PersonField
import com.acrodraw.pdf.ui.components.DictationButton
import com.acrodraw.pdf.ui.components.appendDictation
import com.acrodraw.pdf.data.db.AttachmentEntity
import com.acrodraw.pdf.data.repo.PendingAttachment
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter


/**
 * Panel de la observación. Todo se guarda al escribir, sin botón "Guardar".
 * Los textos se editan en estado local para que el cursor no salte mientras Room guarda.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun PinSheet(
    pin: PinEntity,
    photos: List<PhotoEntity>,
    fields: List<CustomFieldEntity>,
    values: Map<String, String>,
    addingPhoto: Boolean,
    onChange: (PinEntity) -> Unit,
    onSetRfi: (PinEntity, Boolean) -> Unit,
    onDelete: () -> Unit,
    newCameraTarget: () -> Pair<File, Uri>,
    onAddPhotos: (List<Uri>, File?) -> Unit,
    onOpenPhoto: (Int) -> Unit,
    onFieldChange: (fieldId: String, value: String) -> Unit,
    people: List<PersonEntity> = emptyList(),
    specialties: List<SpecialtyEntity> = emptyList(),
    /** Especialidad del plano: sus responsables salen primero en la lista. */
    preferredSpecialty: String? = null,
    events: List<PinEventEntity> = emptyList(),
    onAddPerson: (String) -> Unit = {},
    onAddEvent: (type: PinEventType, text: String, author: String, newStatus: PinStatus?, files: List<PendingAttachment>) -> Unit = { _, _, _, _, _ -> },
    onDeleteEvent: (PinEventEntity) -> Unit = {},
    attachments: Map<String, List<AttachmentEntity>> = emptyMap(),
    nameOf: (Uri) -> String = { it.lastPathSegment ?: "archivo" },
    onMail: (() -> Unit)? = null,
) {
    var registering by remember { mutableStateOf<PinEventType?>(null) }
    var cameraFile by remember { mutableStateOf<File?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = cameraFile
        if (ok && f != null) onAddPhotos(listOf(Uri.fromFile(f)), f) else f?.delete()
        cameraFile = null
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(20)) { uris ->
        onAddPhotos(uris, null)
    }
    val current by rememberUpdatedState(pin)
    var title by remember(pin.id) { mutableStateOf(pin.title) }
    var note by remember(pin.id) { mutableStateOf(pin.note) }
    var assignee by remember(pin.id) { mutableStateOf(pin.assignee) }
    var answer by remember(pin.id) { mutableStateOf(pin.answer.orEmpty()) }
    var answeredBy by remember(pin.id) { mutableStateOf(pin.answeredBy.orEmpty()) }
    var pickingDue by remember { mutableStateOf(false) }
    // Siempre guarda los textos locales, por si Room aún no devolvió la última tecla.
    fun withLocal(p: PinEntity) = p.copy(
        title = title,
        note = note,
        assignee = assignee,
        answer = answer.ifBlank { null },
        answeredBy = answeredBy.ifBlank { null },
    )
    fun save(change: (PinEntity) -> PinEntity) = onChange(withLocal(change(current)))
    val rfi = pin.isRfi

    Column(
        Modifier
            .fillMaxWidth()
            // Con el teclado abierto la ficha se acorta y el campo activo queda a la vista.
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .navigationBarsPadding()
            .padding(bottom = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PinMarker(if (rfi) pin.rfiNumber ?: pin.number else pin.number, pin.status, selected = false, size = 40.dp, rfi = rfi)
            Spacer(Modifier.width(12.dp))
            TextField(
                value = title,
                onValueChange = { title = it; save { p -> p } },
                label = { Text(pin.code) },
                placeholder = { Text(if (rfi) "Asunto de la consulta" else "Título de la observación") },
                textStyle = MaterialTheme.typography.titleLarge,
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                ),
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onDelete) { Icon(Icons.Outlined.Delete, "Eliminar observación") }
        }

        SectionLabel("Tipo")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = !rfi, onClick = { if (rfi) onSetRfi(withLocal(current), false) }, label = { Text("Observación") })
            FilterChip(selected = rfi, onClick = { if (!rfi) onSetRfi(withLocal(current), true) }, label = { Text("RFI (consulta)") })
        }

        // Todo lo de la observación o pregunta va en el recuadro rojo.
        Spacer(Modifier.height(20.dp))
        BlockCard(if (rfi) "Pregunta" else "Observación", AskColor) {
            SectionLabel("Estado")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PinStatus.entries.forEach { s ->
                    val color = StatusColors.of(s)
                    FilterChip(
                        selected = pin.status == s,
                        onClick = { save { p -> p.copy(status = s) } },
                        label = { Text(s.label(rfi)) },
                        leadingIcon = { Box(Modifier.size(10.dp).background(color, MaterialTheme.shapes.extraLarge)) },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = color.copy(alpha = 0.18f)),
                    )
                }
            }

            SectionLabel("Prioridad")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PinPriority.entries.forEach { p ->
                    FilterChip(selected = pin.priority == p, onClick = { save { it.copy(priority = p) } }, label = { Text(p.label()) })
                }
            }

            SectionLabel(if (rfi) "Consulta" else "Descripción")
            OutlinedTextField(
                value = note,
                onValueChange = { note = it; save { p -> p } },
                placeholder = { Text(if (rfi) "¿Qué se necesita aclarar? Cita planos, ejes o especificaciones…" else "Describe lo observado, ubicación, medidas…") },
                trailingIcon = { DictationButton { note = appendDictation(note, it); save { p -> p } } },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                minLines = 3,
                modifier = Modifier.fillMaxWidth(),
            )

            SectionLabel(if (rfi) "Responde" else "Responsable")
            PersonField(
                value = assignee,
                onValueChange = { assignee = it; save { p -> p } },
                people = people,
                specialties = specialties,
                placeholder = if (rfi) "Proyectista o especialista que debe responder" else "Quién debe levantar la observación",
                preferredSpecialty = preferredSpecialty,
                onAddToCatalog = onAddPerson,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            val due = pin.dueDate?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate() }
            val dueOpen = pin.status == PinStatus.OPEN || pin.status == PinStatus.IN_PROGRESS
            val dueText: String? = due?.takeIf { dueOpen }?.let { d ->
                val days = java.time.temporal.ChronoUnit.DAYS.between(LocalDate.now(), d)
                if (days < 0) "Vencida hace ${-days} días" else if (days == 0L) "Vence hoy" else "Faltan $days días"
            }
            OutlinedTextField(
                value = due?.format(SHEET_DATE).orEmpty(),
                onValueChange = {},
                readOnly = true,
                label = { Text("Fecha límite") },
                trailingIcon = {
                    Row {
                        if (due != null) IconButton(onClick = { save { p -> p.copy(dueDate = null) } }) { Icon(Icons.Outlined.Clear, "Quitar fecha") }
                        IconButton(onClick = { pickingDue = true }) { Icon(Icons.Outlined.CalendarMonth, "Elegir fecha") }
                    }
                },
                supportingText = if (dueText != null) {
                    { Text(dueText) }
                } else null,
                modifier = Modifier.fillMaxWidth(),
            )
            if (pickingDue) {
                val state = rememberDatePickerState(
                    initialSelectedDateMillis = (due ?: LocalDate.now()).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
                )
                DatePickerDialog(
                    onDismissRequest = { pickingDue = false },
                    confirmButton = {
                        TextButton(onClick = {
                            state.selectedDateMillis?.let { ms ->
                                val day = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
                                save { p -> p.copy(dueDate = day.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()) }
                            }
                            pickingDue = false
                        }) { Text("Aceptar") }
                    },
                    dismissButton = { TextButton(onClick = { pickingDue = false }) { Text("Cancelar") } },
                ) { DatePicker(state) }
            }

            if (onMail != null) {
                Spacer(Modifier.height(4.dp))
                OutlinedButton(onClick = onMail, enabled = assignee.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Outlined.Email, null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (assignee.isBlank()) "Asigna un responsable para enviarle esta observación" else "Enviar por correo a ${assignee.trim()}", maxLines = 1)
                }
            }

            SectionLabel(if (photos.isEmpty()) "Fotos" else "Fotos (${photos.size})")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(
                    onClick = {
                        val (file, uri) = newCameraTarget()
                        cameraFile = file
                        camera.launch(uri)
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Outlined.PhotoCamera, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Tomar foto")
                }
                OutlinedButton(
                    onClick = { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Outlined.PhotoLibrary, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Galería")
                }
            }
            if (photos.isNotEmpty() || addingPhoto) {
                Spacer(Modifier.height(12.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(photos, key = { _, p -> p.id }) { i, photo ->
                        PhotoThumb(photo, Modifier.size(104.dp).clip(MaterialTheme.shapes.medium).clickable { onOpenPhoto(i) })
                    }
                    if (addingPhoto) item {
                        Box(Modifier.size(104.dp).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainerHighest), Alignment.Center) {
                            CircularProgressIndicator(Modifier.size(28.dp))
                        }
                    }
                }
            }

            if (fields.isNotEmpty()) {
                SectionLabel("Campos adicionales")
                fields.forEach { field ->
                    CustomFieldInput(pin.id, field, values[field.id].orEmpty()) { onFieldChange(field.id, it) }
                    Spacer(Modifier.height(8.dp))
                }
            } else {
                Text(
                    "Puedes definir campos adicionales (partida, contratista…) en el menú del proyecto.",
                    Modifier.padding(top = 16.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // Respuesta o subsanación en el recuadro verde.
        Spacer(Modifier.height(16.dp))
        if (rfi) {
            BlockCard("Respuesta", if (answer.isBlank()) MaterialTheme.colorScheme.outline else FixColor) {
            OutlinedTextField(
                value = answer,
                onValueChange = { text ->
                    val first = answer.isBlank() && text.isNotBlank()
                    answer = text
                    save { p ->
                        if (first && p.answeredAt == null) {
                            // Primera respuesta: se fecha y, si estaba sin respuesta, pasa a Respondida.
                            p.copy(answeredAt = System.currentTimeMillis(), status = if (p.status == PinStatus.OPEN) PinStatus.RESOLVED else p.status)
                        } else if (text.isBlank()) p.copy(answeredAt = null) else p
                    }
                },
                placeholder = { Text("Respuesta del proyectista") },
                trailingIcon = {
                    DictationButton { spoken ->
                        val first = answer.isBlank()
                        answer = appendDictation(answer, spoken)
                        save { p -> if (first && p.answeredAt == null) p.copy(answeredAt = System.currentTimeMillis(), status = if (p.status == PinStatus.OPEN) PinStatus.RESOLVED else p.status) else p }
                    }
                },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                minLines = 3,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            PersonField(
                value = answeredBy,
                onValueChange = { answeredBy = it; save { p -> p } },
                people = people,
                specialties = specialties,
                label = "Respondido por",
                preferredSpecialty = preferredSpecialty,
                onAddToCatalog = onAddPerson,
                modifier = Modifier.fillMaxWidth(),
            )
            pin.answeredAt?.let { at ->
                Text(
                    "Respondida el " + Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate().format(SHEET_DATE),
                    Modifier.padding(start = 16.dp, top = 4.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            }
        } else {
            BlockCard("Subsanación", FixColor) {
                FixList(
                    pin = pin,
                    fixes = events.filter { it.type == PinEventType.FIX },
                    attachments = attachments,
                    onRegister = { registering = PinEventType.FIX },
                    onDelete = onDeleteEvent,
                )
            }
        }

        SectionLabel("Historial")
        PinHistory(pin = pin, events = events, attachments = attachments, onComment = { registering = PinEventType.COMMENT }, onDelete = onDeleteEvent)
        registering?.let { type ->
            EventDialog(
                pin = withLocal(current),
                type = type,
                people = people,
                specialties = specialties,
                preferredSpecialty = preferredSpecialty,
                newCameraTarget = newCameraTarget,
                nameOf = nameOf,
                onAddPerson = onAddPerson,
                onDismiss = { registering = null },
                onSave = { text, author, status, files ->
                    onAddEvent(type, text, author, status, files)
                    registering = null
                },
            )
        }
        Spacer(Modifier.height(8.dp))
    }
}

private val SHEET_DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy")

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        Modifier.padding(top = 20.dp, bottom = 8.dp),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
    )
}
