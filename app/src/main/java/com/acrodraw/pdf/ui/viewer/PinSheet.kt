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
fun PinSheet(pin: PinEntity, onChange: (PinEntity) -> Unit, onDelete: () -> Unit) {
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

        SectionLabel("Fotos")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = {}, enabled = false, modifier = Modifier.weight(1f)) {
                Icon(Icons.Outlined.PhotoCamera, null)
                Spacer(Modifier.width(8.dp))
                Text("Tomar foto")
            }
            OutlinedButton(onClick = {}, enabled = false, modifier = Modifier.weight(1f)) {
                Icon(Icons.Outlined.PhotoLibrary, null)
                Spacer(Modifier.width(8.dp))
                Text("Galería")
            }
        }
        Text(
            "Las fotos y los campos adicionales llegan en la fase 2.",
            Modifier.padding(top = 8.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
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
