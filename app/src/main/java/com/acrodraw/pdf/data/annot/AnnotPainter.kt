package com.acrodraw.pdf.data.annot

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import com.acrodraw.pdf.data.db.AnnotationEntity
import com.acrodraw.pdf.data.db.AnnotationType
import com.acrodraw.pdf.data.measure.MeasureMath
import com.acrodraw.pdf.data.measure.NPoint

/** Dibuja anotaciones sobre un Canvas de Android de [w]×[h]: visor, recortes e imágenes de informe. */
object AnnotPainter {
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD }

    fun draw(canvas: Canvas, w: Float, h: Float, annotations: List<AnnotationEntity>) {
        annotations.forEach { a -> draw(canvas, w, h, a.type, MeasureMath.decode(a.points), a.text, a.colorArgb.toInt(), a.weight) }
    }

    fun draw(canvas: Canvas, w: Float, h: Float, type: AnnotationType, points: List<NPoint>, label: String, color: Int, weight: Float) {
        if (type == AnnotationType.TEXT) {
            val a = points.firstOrNull() ?: return
            if (label.isBlank()) return
            val size = AnnotGeometry.textSize(w, h, weight)
            text.textSize = size
            text.color = color
            val lines = label.lines()
            val x = a.x * w
            var y = a.y * h
            val width = lines.maxOf { text.measureText(it) }
            fill.color = 0xE6FFFFFF.toInt()
            canvas.drawRect(x, y, x + width + size * 0.6f, y + lines.size * size * 1.25f + size * 0.4f, fill)
            stroke.color = color
            stroke.strokeWidth = AnnotGeometry.strokeWidth(w, h, 0.6f)
            canvas.drawRect(x, y, x + width + size * 0.6f, y + lines.size * size * 1.25f + size * 0.4f, stroke)
            lines.forEach { line ->
                y += size * 1.25f
                canvas.drawText(line, x + size * 0.3f, y - size * 0.1f, text)
            }
            return
        }
        val shape = AnnotGeometry.shape(type, points, w, h, weight) ?: return
        stroke.color = color
        stroke.strokeWidth = shape.strokeWidth
        shape.strokes.forEach { line ->
            val path = Path()
            line.forEachIndexed { i, p -> if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y) }
            if (shape.closed) path.close()
            canvas.drawPath(path, stroke)
        }
        shape.head?.let { head ->
            fill.color = color
            val path = Path()
            head.forEachIndexed { i, p -> if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y) }
            path.close()
            canvas.drawPath(path, fill)
        }
    }
}
