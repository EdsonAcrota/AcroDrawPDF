package com.acrodraw.pdf.ui.viewer

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.acrodraw.pdf.data.db.PinPriority
import com.acrodraw.pdf.data.db.PinStatus
import com.acrodraw.pdf.ui.components.PinMarker
import com.acrodraw.pdf.ui.sample.SamplePin
import com.acrodraw.pdf.ui.theme.StatusColors
import com.acrodraw.pdf.ui.theme.label

private fun PinPriority.label() = when (this) {
    PinPriority.LOW -> "Baja"
    PinPriority.MEDIUM -> "Media"
    PinPriority.HIGH -> "Alta"
    PinPriority.CRITICAL -> "Crítica"
}

/** Panel de la observación: todo se guarda al escribir, sin botón "Guardar". */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PinSheet(pin: SamplePin, onChange: (SamplePin) -> Unit, onDelete: () -> Unit) {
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
                value = pin.title,
                onValueChange = { onChange(pin.copy(title = it)) },
                placeholder = { Text("Título de la observación") },
                textStyle = MaterialTheme.typography.titleLarge,
                singleLine = true,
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
                    onClick = { onChange(pin.copy(status = s)) },
                    label = { Text(s.label()) },
                    leadingIcon = { Box(Modifier.size(10.dp).background(color, MaterialTheme.shapes.extraLarge)) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = color.copy(alpha = 0.18f)),
                )
            }
        }

        SectionLabel("Prioridad")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PinPriority.entries.forEach { p ->
                FilterChip(selected = pin.priority == p, onClick = { onChange(pin.copy(priority = p)) }, label = { Text(p.label()) })
            }
        }

        SectionLabel("Fotos")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = { onChange(pin.copy(photoCount = pin.photoCount + 1)) }, modifier = Modifier.weight(1f)) {
                Icon(Icons.Outlined.PhotoCamera, null)
                Spacer(Modifier.width(8.dp))
                Text("Tomar foto")
            }
            OutlinedButton(onClick = { onChange(pin.copy(photoCount = pin.photoCount + 1)) }, modifier = Modifier.weight(1f)) {
                Icon(Icons.Outlined.PhotoLibrary, null)
                Spacer(Modifier.width(8.dp))
                Text("Galería")
            }
        }
        if (pin.photoCount > 0) {
            Spacer(Modifier.height(12.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items((1..pin.photoCount).toList()) { i ->
                    Box(
                        Modifier
                            .size(96.dp)
                            .clip(MaterialTheme.shapes.medium)
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Outlined.Image, "Foto $i", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        SectionLabel("Observación")
        OutlinedTextField(
            value = pin.note,
            onValueChange = { onChange(pin.copy(note = it)) },
            placeholder = { Text("Describe lo observado, ubicación, medidas…") },
            minLines = 3,
            modifier = Modifier.fillMaxWidth(),
        )

        SectionLabel("Campos adicionales")
        val fields = listOf("Partida", "Contratista")
        fields.forEach { name ->
            OutlinedTextField(
                value = pin.customFields[name].orEmpty(),
                onValueChange = { onChange(pin.copy(customFields = pin.customFields + (name to it))) },
                label = { Text(name) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            )
        }
        Text(
            "Los campos adicionales se definen por proyecto.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Start,
        )
        Spacer(Modifier.height(16.dp))
        HorizontalDivider()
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
