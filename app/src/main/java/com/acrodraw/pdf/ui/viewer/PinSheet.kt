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

private fun PinPriority.label() = when (this) {
    PinPriority.LOW -> "Baja"
    PinPriority.MEDIUM -> "Media"
    PinPriority.HIGH -> "Alta"
    PinPriority.CRITICAL -> "Crítica"
}

/**
 * Panel de la observación. Todo se guarda al escribir, sin botón "Guardar".
 * Los textos se editan en estado local para que el cursor no salte mientras Room guarda.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PinSheet(
    pin: PinEntity,
    photos: List<PhotoEntity>,
    fields: List<CustomFieldEntity>,
    values: Map<String, String>,
    addingPhoto: Boolean,
    onChange: (PinEntity) -> Unit,
    onDelete: () -> Unit,
    newCameraTarget: () -> Pair<File, Uri>,
    onAddPhotos: (List<Uri>, File?) -> Unit,
    onOpenPhoto: (Int) -> Unit,
    onFieldChange: (fieldId: String, value: String) -> Unit,
) {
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
    // Siempre guarda los textos locales, por si Room aún no devolvió la última tecla.
    fun save(change: (PinEntity) -> PinEntity) = onChange(change(current).copy(title = title, note = note))

    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .navigationBarsPadding()
            .padding(bottom = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PinMarker(pin.number, pin.status, selected = false, size = 40.dp)
            Spacer(Modifier.width(12.dp))
            TextField(
                value = title,
                onValueChange = { title = it; save { p -> p } },
                placeholder = { Text("Título de la observación") },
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

        SectionLabel("Estado")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PinStatus.entries.forEach { s ->
                val color = StatusColors.of(s)
                FilterChip(
                    selected = pin.status == s,
                    onClick = { save { p -> p.copy(status = s) } },
                    label = { Text(s.label()) },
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

        SectionLabel("Observación")
        OutlinedTextField(
            value = note,
            onValueChange = { note = it; save { p -> p } },
            placeholder = { Text("Describe lo observado, ubicación, medidas…") },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            minLines = 3,
            modifier = Modifier.fillMaxWidth(),
        )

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
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        Modifier.padding(top = 20.dp, bottom = 8.dp),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
    )
}
