package com.acrodraw.pdf.ui.viewer

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.CropSquare
import androidx.compose.material.icons.outlined.Gesture
import androidx.compose.material.icons.outlined.NorthEast
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.acrodraw.pdf.data.annot.AnnotPainter
import com.acrodraw.pdf.data.db.AnnotationEntity
import com.acrodraw.pdf.data.db.AnnotationType
import com.acrodraw.pdf.data.measure.NPoint

/** Colores de anotación: rojo, azul, verde, naranja y negro. */
val ANNOT_COLORS = listOf(0xFFD93F3FL, 0xFF1F5FBFL, 0xFF2E9D5BL, 0xFFE07A1FL, 0xFF1B1F27L)

fun AnnotationType.label(): String = when (this) {
    AnnotationType.CLOUD -> "Nube"
    AnnotationType.ARROW -> "Flecha"
    AnnotationType.RECT -> "Rectángulo"
    AnnotationType.TEXT -> "Texto"
    AnnotationType.PEN -> "Trazo"
}

private fun AnnotationType.icon(): ImageVector = when (this) {
    AnnotationType.CLOUD -> Icons.Outlined.Cloud
    AnnotationType.ARROW -> Icons.Outlined.NorthEast
    AnnotationType.RECT -> Icons.Outlined.CropSquare
    AnnotationType.TEXT -> Icons.Outlined.TextFields
    AnnotationType.PEN -> Icons.Outlined.Gesture
}

/** Anotación en curso mientras se arrastra el dedo. */
class AnnotDraft(val type: AnnotationType, val points: List<NPoint>, val color: Long)

/** Dibuja las anotaciones de la página (y la que se está haciendo) con el mismo pintor de los informes. */
@Composable
fun AnnotOverlay(annotations: List<AnnotationEntity>, draft: AnnotDraft?) {
    Canvas(Modifier.fillMaxSize()) {
        drawIntoCanvas { c ->
            AnnotPainter.draw(c.nativeCanvas, size.width, size.height, annotations)
            draft?.let { d -> AnnotPainter.draw(c.nativeCanvas, size.width, size.height, d.type, d.points, "", d.color.toInt(), 1f) }
        }
    }
}

@Composable
fun AnnotToolbar(
    tool: AnnotationType,
    color: Long,
    canUndo: Boolean,
    onTool: (AnnotationType) -> Unit,
    onColor: (Long) -> Unit,
    onUndo: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(modifier, shape = MaterialTheme.shapes.large, tonalElevation = 4.dp, shadowElevation = 4.dp) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    when (tool) {
                        AnnotationType.TEXT -> "Toca donde va el texto"
                        AnnotationType.PEN -> "Dibuja con un dedo"
                        else -> "Arrastra para dibujar"
                    } + " · toca una anotación para editarla · dos dedos para moverte",
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall,
                )
                if (canUndo) IconButton(onClick = onUndo) { Icon(Icons.AutoMirrored.Outlined.Undo, "Deshacer última anotación") }
                IconButton(onClick = onClose) { Icon(Icons.Outlined.Close, "Salir de anotaciones") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                AnnotationType.entries.forEach { t ->
                    val active = t == tool
                    IconButton(
                        onClick = { onTool(t) },
                        modifier = Modifier
                            .size(40.dp)
                            .background(if (active) MaterialTheme.colorScheme.primaryContainer else Color.Transparent, MaterialTheme.shapes.medium),
                    ) {
                        Icon(t.icon(), t.label(), tint = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Spacer(Modifier.width(8.dp))
                ColorDots(color, onColor)
            }
        }
    }
}

@Composable
private fun ColorDots(color: Long, onColor: (Long) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ANNOT_COLORS.forEach { c ->
            Box(
                Modifier
                    .size(24.dp)
                    .background(Color(c.toInt()), CircleShape)
                    .then(if (c == color) Modifier.border(3.dp, MaterialTheme.colorScheme.primaryContainer, CircleShape) else Modifier)
                    .clickable { onColor(c) },
            )
        }
    }
}

/** Escribir o corregir el texto de una anotación. */
@Composable
fun AnnotTextDialog(initial: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Texto en el plano") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text("Ej.: Verificar nivel de piso terminado") },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                minLines = 2,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = { TextButton(onClick = { onConfirm(text.trim()) }, enabled = text.isNotBlank()) { Text("Aceptar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

/** Editar una anotación ya hecha: color, grosor, texto o borrarla. */
@Composable
fun AnnotEditDialog(a: AnnotationEntity, onSave: (AnnotationEntity) -> Unit, onDelete: () -> Unit, onDismiss: () -> Unit) {
    var color by remember { mutableStateOf(a.colorArgb) }
    var weight by remember { mutableStateOf(a.weight) }
    var text by remember { mutableStateOf(a.text) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(a.type.label()) },
        text = {
            Column {
                if (a.type == AnnotationType.TEXT) {
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(12.dp))
                }
                Text("Color", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(6.dp))
                ColorDots(color) { color = it }
                Spacer(Modifier.height(12.dp))
                Text(if (a.type == AnnotationType.TEXT) "Tamaño" else "Grosor", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0.6f to "Fino", 1f to "Normal", 1.8f to "Grueso").forEach { (w, l) ->
                        FilterChip(selected = weight == w, onClick = { weight = w }, label = { Text(l) })
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(a.copy(colorArgb = color, weight = weight, text = text.trim())) },
                enabled = a.type != AnnotationType.TEXT || text.isNotBlank(),
            ) { Text("Guardar") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onDelete) { Text("Borrar", color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = onDismiss) { Text("Cancelar") }
            }
        },
    )
}
