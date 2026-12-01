package com.acrodraw.pdf.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.acrodraw.pdf.data.db.PinStatus
import com.acrodraw.pdf.ui.sample.SamplePin
import com.acrodraw.pdf.ui.theme.StatusColors

/** Marcador numerado con el color del estado. Mantiene su tamaño en pantalla con cualquier zoom. */
@Composable
fun PinMarker(number: Int, status: PinStatus, selected: Boolean, modifier: Modifier = Modifier, size: Dp = 30.dp) {
    val color = StatusColors.of(status)
    Box(
        modifier
            .size(if (selected) size + 6.dp else size)
            .shadow(if (selected) 8.dp else 3.dp, CircleShape)
            .background(Color.White, CircleShape)
            .padding(2.5.dp)
            .background(color, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            number.toString(),
            color = Color.White,
            fontWeight = FontWeight.Bold,
            fontSize = if (number > 99) 10.sp else 13.sp,
        )
    }
}

/** Fila con un punto de color y el conteo de pines por estado. */
@Composable
fun StatusCounts(pins: List<SamplePin>, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        PinStatus.entries.filter { it != PinStatus.DISMISSED }.forEach { status ->
            val count = pins.count { it.status == status }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).background(StatusColors.of(status), CircleShape))
                Spacer(Modifier.width(4.dp))
                Text("$count", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

/**
 * Dibujo de un plano de ejemplo. Solo para el prototipo: en la fase 1 aquí se muestra
 * la página real renderizada con PdfRenderer.
 */
@Composable
fun SamplePlanCanvas(modifier: Modifier = Modifier, variant: Int = 0) {
    val line = Color(0xFF2B3A55)
    val thin = Color(0xFF9AA6BA)
    Canvas(modifier.background(Color.White)) {
        val w = size.width
        val h = size.height
        val wall = Stroke(width = w * 0.008f)
        val inner = Stroke(width = w * 0.004f)
        // Grilla de ejes
        for (i in 1..5) {
            val x = w * i / 6f
            drawLine(thin, Offset(x, h * 0.04f), Offset(x, h * 0.96f), strokeWidth = 1f)
        }
        for (i in 1..4) {
            val y = h * i / 5f
            drawLine(thin, Offset(w * 0.04f, y), Offset(w * 0.96f, y), strokeWidth = 1f)
        }
        // Perímetro
        drawRect(line, Offset(w * 0.08f, h * 0.1f), Size(w * 0.84f, h * 0.8f), style = wall)
        // Ambientes
        if (variant == 0) {
            drawLine(line, Offset(w * 0.45f, h * 0.1f), Offset(w * 0.45f, h * 0.62f), strokeWidth = inner.width)
            drawLine(line, Offset(w * 0.08f, h * 0.42f), Offset(w * 0.45f, h * 0.42f), strokeWidth = inner.width)
            drawLine(line, Offset(w * 0.45f, h * 0.5f), Offset(w * 0.92f, h * 0.5f), strokeWidth = inner.width)
            drawLine(line, Offset(w * 0.62f, h * 0.5f), Offset(w * 0.62f, h * 0.9f), strokeWidth = inner.width)
            drawLine(line, Offset(w * 0.08f, h * 0.62f), Offset(w * 0.45f, h * 0.62f), strokeWidth = inner.width)
            drawPlanDoorArc(line, Offset(w * 0.45f, h * 0.3f), w * 0.06f)
            drawPlanDoorArc(line, Offset(w * 0.62f, h * 0.7f), w * 0.06f)
        } else {
            for (i in 1..3) {
                val x = w * (0.08f + 0.21f * i)
                drawLine(line, Offset(x, h * 0.1f), Offset(x, h * 0.9f), strokeWidth = inner.width)
            }
        }
        // Columnas
        for (cx in listOf(0.08f, 0.45f, 0.92f)) for (cy in listOf(0.1f, 0.5f, 0.9f)) {
            val s = w * 0.022f
            drawRect(line, Offset(w * cx - s / 2, h * cy - s / 2), Size(s, s))
        }
    }
}

private fun DrawScope.drawPlanDoorArc(color: Color, hinge: Offset, r: Float) {
    drawArc(color, 0f, 90f, false, Offset(hinge.x - r, hinge.y - r), Size(r * 2, r * 2), style = Stroke(1.5f))
}
