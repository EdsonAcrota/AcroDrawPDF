package com.acrodraw.pdf.ui.viewer

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.acrodraw.pdf.data.db.MeasurementEntity
import com.acrodraw.pdf.data.db.MeasurementType
import com.acrodraw.pdf.data.measure.MeasureMath
import com.acrodraw.pdf.data.measure.NPoint
import kotlin.math.roundToInt

enum class MeasureTool(val label: String) {
    CALIBRATE("Calibrar"),
    DISTANCE("Distancia"),
    POLYLINE("Polilínea"),
    AREA("Área"),
}

private val MeasureColor = Color(0xFFE07A1F)
private val DraftColor = Color(0xFF1F6FD9)

fun MeasurementEntity.display(): String = when (type) {
    MeasurementType.AREA -> MeasureMath.formatArea(value)
    else -> MeasureMath.formatLength(value)
}

/** Coloca el contenido centrado en (x, y) de la página. */
private fun Modifier.centerAt(x: Float, y: Float) = layout { measurable, constraints ->
    val p = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
    layout(0, 0) { p.place((x - p.width / 2f).roundToInt(), (y - p.height / 2f).roundToInt()) }
}

/** Dibuja mediciones guardadas y la que se está trazando. Las líneas y etiquetas no engordan con el zoom. */
@Composable
fun MeasureOverlay(
    measurements: List<MeasurementEntity>,
    draft: List<NPoint>,
    draftTool: MeasureTool?,
    pageW: Float,
    pageH: Float,
    zoom: Float,
    onSelect: (MeasurementEntity) -> Unit,
) {
    Canvas(Modifier.fillMaxSize()) {
        val stroke = 2.5.dp.toPx() / zoom
        val arm = 7.dp.toPx() / zoom
        val thin = 1.2.dp.toPx() / zoom
        fun px(p: NPoint) = Offset(p.x * size.width, p.y * size.height)
        fun path(points: List<NPoint>, close: Boolean) = Path().apply {
            points.forEachIndexed { i, p -> val o = px(p); if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) }
            if (close) close()
        }
        measurements.forEach { m ->
            val pts = MeasureMath.decode(m.points)
            val closed = m.type == MeasurementType.AREA
            if (closed) drawPath(path(pts, true), MeasureColor.copy(alpha = 0.15f))
            drawPath(path(pts, closed), MeasureColor, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
            pts.forEach { drawCross(px(it), arm, thin, MeasureColor) }
        }
        if (draft.isNotEmpty()) {
            val closed = draftTool == MeasureTool.AREA && draft.size > 2
            if (closed) drawPath(path(draft, true), DraftColor.copy(alpha = 0.12f))
            drawPath(path(draft, closed), DraftColor, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
            draft.forEach { drawCross(px(it), arm * 1.3f, thin, DraftColor, halo = true) }
        }
    }
    measurements.forEach { m ->
        val pts = MeasureMath.decode(m.points)
        if (pts.isEmpty()) return@forEach
        val anchor = when (m.type) {
            MeasurementType.AREA -> NPoint(pts.map { it.x }.average().toFloat(), pts.map { it.y }.average().toFloat())
            MeasurementType.DISTANCE -> NPoint((pts.first().x + pts.last().x) / 2, (pts.first().y + pts.last().y) / 2)
            MeasurementType.POLYLINE -> pts.last()
        }
        Surface(
            color = MeasureColor,
            shape = RoundedCornerShape(8.dp),
            shadowElevation = 2.dp,
            modifier = Modifier
                .centerAt(anchor.x * pageW, anchor.y * pageH)
                .graphicsLayer { scaleX = 1f / zoom; scaleY = 1f / zoom }
                .clickable { onSelect(m) },
        ) {
            Text(
                if (m.label.isBlank()) m.display() else "${m.label}: ${m.display()}",
                Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                color = Color.White,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

/** Cruz fina centrada en [c]; con [halo] lleva un borde blanco para verse sobre líneas oscuras. */
fun DrawScope.drawCross(c: Offset, arm: Float, width: Float, color: Color, halo: Boolean = false) {
    if (halo) {
        drawLine(Color.White, Offset(c.x - arm, c.y), Offset(c.x + arm, c.y), width * 3)
        drawLine(Color.White, Offset(c.x, c.y - arm), Offset(c.x, c.y + arm), width * 3)
    }
    drawLine(color, Offset(c.x - arm, c.y), Offset(c.x + arm, c.y), width)
    drawLine(color, Offset(c.x, c.y - arm), Offset(c.x, c.y + arm), width)
}

/**
 * Lupa circular que amplía la zona bajo el dedo, con una cruz en el punto exacto.
 * [mag] = píxeles de lupa por píxel de página ajustada. [detail] es la zona nítida que ya
 * se muestra en pantalla, ubicada en [detailRect] (píxeles de página).
 */
@Composable
fun Loupe(
    point: NPoint,
    base: ImageBitmap?,
    detail: ImageBitmap?,
    detailRect: Rect?,
    pageW: Float,
    pageH: Float,
    mag: Float,
    draft: List<NPoint>,
    closeArea: Boolean,
    modifier: Modifier = Modifier,
) {
    Canvas(
        modifier
            .shadow(8.dp, CircleShape)
            .clip(CircleShape)
            .background(Color.White)
            .border(2.dp, DraftColor, CircleShape),
    ) {
        val cx = size.width / 2
        val cy = size.height / 2
        // Página → lupa: el punto queda en el centro.
        fun map(p: NPoint) = Offset(cx + (p.x - point.x) * pageW * mag, cy + (p.y - point.y) * pageH * mag)
        // Misma imagen que se ve en pantalla (base + zona nítida), en coordenadas de página:
        // lo que marca la retícula es exactamente donde queda el punto.
        withTransform({
            translate(cx - point.x * pageW * mag, cy - point.y * pageH * mag)
            scale(mag, mag, pivot = Offset.Zero)
        }) {
            if (base != null) drawImage(base, dstSize = IntSize(pageW.roundToInt(), pageH.roundToInt()))
            if (detail != null && detailRect != null) {
                drawImage(
                    detail,
                    dstOffset = IntOffset(detailRect.left.roundToInt(), detailRect.top.roundToInt()),
                    dstSize = IntSize(detailRect.width.roundToInt(), detailRect.height.roundToInt()),
                )
            }
        }
        val line = 2.dp.toPx()
        val chain = draft + point
        if (chain.size > 1) {
            val path = Path().apply {
                chain.forEachIndexed { i, p -> val o = map(p); if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) }
                if (closeArea && chain.size > 2) close()
            }
            drawPath(path, DraftColor.copy(alpha = 0.8f), style = Stroke(line, cap = StrokeCap.Round))
        }
        draft.forEach { drawCross(map(it), 8.dp.toPx(), 1.5.dp.toPx(), DraftColor) }
        // Retícula del punto que se está colocando.
        drawCross(Offset(cx, cy), size.width / 2, 1.dp.toPx(), Color(0xFFD32F2F))
        drawCircle(Color(0xFFD32F2F), 3.dp.toPx(), Offset(cx, cy), style = Stroke(1.dp.toPx()))
    }
}

/** Barra de herramientas de medición, sobre el plano. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MeasureToolbar(
    tool: MeasureTool,
    points: Int,
    live: String?,
    scaleLabel: String?,
    onTool: (MeasureTool) -> Unit,
    onRatio: () -> Unit,
    onUndo: () -> Unit,
    onFinish: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(modifier, shape = MaterialTheme.shapes.large, tonalElevation = 4.dp, shadowElevation = 4.dp) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        scaleLabel?.let { "Escala de esta página: $it" } ?: "Página sin calibrar",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (scaleLabel == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        hint(tool, points, live),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                }
                if (points > 0) IconButton(onClick = onUndo) { Icon(Icons.AutoMirrored.Outlined.Undo, "Quitar último punto") }
                val canFinish = (tool == MeasureTool.POLYLINE && points >= 2) || (tool == MeasureTool.AREA && points >= 3) ||
                    (tool == MeasureTool.CALIBRATE && points == 2)
                if (canFinish) IconButton(onClick = onFinish) { Icon(Icons.Outlined.Check, "Terminar medición") }
                IconButton(onClick = onClose) { Icon(Icons.Outlined.Close, "Salir de medición") }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MeasureTool.entries.forEach { t ->
                    FilterChip(
                        selected = tool == t,
                        onClick = { onTool(t) },
                        enabled = t == MeasureTool.CALIBRATE || scaleLabel != null,
                        label = { Text(t.label) },
                    )
                }
                if (tool == MeasureTool.CALIBRATE) {
                    TextButton(onClick = onRatio) { Text("Usar relación 1:N") }
                }
            }
        }
    }
}

private fun hint(tool: MeasureTool, points: Int, live: String?): String = when (tool) {
    MeasureTool.CALIBRATE -> if (points == 0) "Mantén el dedo en el inicio de una cota conocida, ajusta con la lupa y suelta" else if (points == 1) "Ahora el final de la cota" else "Arrastra las cruces si hace falta y toca ✓"
    MeasureTool.DISTANCE -> if (points == 0) "Mantén el dedo, ajusta con la lupa y suelta. Arrastra una cruz para moverla" else "Ahora el segundo punto"
    MeasureTool.POLYLINE -> if (points < 2) "Marca los puntos del recorrido (suelta para fijar cada uno)" else "Longitud: $live · ✓ para terminar"
    MeasureTool.AREA -> if (points < 3) "Marca los vértices del área (suelta para fijar cada uno)" else "Área: $live · ✓ para terminar"
}

/** Distancia real entre los dos puntos tocados, para calibrar. */
@Composable
fun CalibrateDistanceDialog(onDismiss: () -> Unit, onConfirm: (meters: Double) -> Unit) {
    var text by remember { mutableStateOf("") }
    var unit by remember { mutableStateOf("m") }
    val value = text.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("¿Cuánto mide en la realidad?") },
        text = {
            Column {
                Text(
                    "Escribe la medida real entre los dos puntos, por ejemplo la cota de un eje.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    text, { text = it },
                    label = { Text("Medida real") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("m", "cm", "mm").forEach { u -> FilterChip(selected = unit == u, onClick = { unit = u }, label = { Text(u) }) }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { value?.let { onConfirm(it * when (unit) { "cm" -> 0.01; "mm" -> 0.001; else -> 1.0 }) } },
                enabled = value != null,
            ) { Text("Calibrar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

/** Escala por relación (1:50, 1:100…). Supone que el PDF se exportó a tamaño real de papel. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CalibrateRatioDialog(onDismiss: () -> Unit, onConfirm: (ratio: Double) -> Unit) {
    var text by remember { mutableStateOf("") }
    val value = text.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Escala del plano") },
        text = {
            Column {
                Text(
                    "Sirve si el PDF se exportó a tamaño real de hoja (A1, A3…). Si dudas, calibra con una cota conocida.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(20, 25, 50, 75, 100, 200, 500).forEach { r ->
                        FilterChip(selected = text == "$r", onClick = { text = "$r" }, label = { Text("1:$r") })
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("1 : ", style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(
                        text, { text = it },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.width(140.dp),
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = { value?.let(onConfirm) }, enabled = value != null) { Text("Aplicar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

/** Detalle de una medición: nombre y eliminar. */
@Composable
fun MeasurementDialog(m: MeasurementEntity, onSave: (String) -> Unit, onDelete: () -> Unit, onDismiss: () -> Unit) {
    var label by remember(m.id) { mutableStateOf(m.label) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                when (m.type) {
                    MeasurementType.DISTANCE -> "Distancia"
                    MeasurementType.POLYLINE -> "Longitud"
                    MeasurementType.AREA -> "Área"
                } + ": " + m.display(),
            )
        },
        text = {
            OutlinedTextField(
                label, { label = it },
                label = { Text("Nombre (opcional)") },
                placeholder = { Text("Ej. Muro eje B") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = { TextButton(onClick = { onSave(label) }) { Text("Guardar") } },
        dismissButton = {
            Row {
                TextButton(onClick = onDelete) { Text("Eliminar", color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = onDismiss) { Text("Cancelar") }
            }
        },
    )
}
