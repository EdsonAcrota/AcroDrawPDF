package com.acrodraw.pdf.data.measure

import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot

/** Punto normalizado 0..1 sobre la página. */
data class NPoint(val x: Float, val y: Float)

/** Pulgadas por punto PDF (1/72") convertidas a metros. */
const val METERS_PER_PDF_POINT = 0.0254 / 72.0

/**
 * Cálculos de medición. Toda la geometría se hace en puntos PDF (la unidad física de la hoja)
 * y luego se multiplica por la escala calibrada de la página: metros reales por punto PDF.
 */
object MeasureMath {
    /** Escala a partir de la relación del plano (1:50 → 50), si el PDF se exportó a tamaño real de papel. */
    fun metersPerPointFromRatio(ratio: Double): Double = METERS_PER_PDF_POINT * ratio

    /** Escala a partir de dos puntos cuya distancia real se conoce. */
    fun metersPerPointFromTwoPoints(a: NPoint, b: NPoint, pageWidthPt: Float, pageHeightPt: Float, realMeters: Double): Double? {
        val d = distancePt(a, b, pageWidthPt, pageHeightPt)
        return if (d <= 0.0 || realMeters <= 0.0) null else realMeters / d
    }

    /** Relación equivalente 1:N de una escala, para mostrarla. */
    fun ratioOf(metersPerPoint: Double): Double = metersPerPoint / METERS_PER_PDF_POINT

    fun distancePt(a: NPoint, b: NPoint, w: Float, h: Float): Double =
        hypot(((b.x - a.x) * w).toDouble(), ((b.y - a.y) * h).toDouble())

    fun lengthPt(points: List<NPoint>, w: Float, h: Float, closed: Boolean = false): Double {
        if (points.size < 2) return 0.0
        val open = points.zipWithNext().sumOf { (a, b) -> distancePt(a, b, w, h) }
        return if (closed && points.size > 2) open + distancePt(points.last(), points.first(), w, h) else open
    }

    /** Área del polígono en puntos² (fórmula del cordón de zapato). */
    fun areaPt2(points: List<NPoint>, w: Float, h: Float): Double {
        if (points.size < 3) return 0.0
        var sum = 0.0
        for (i in points.indices) {
            val a = points[i]
            val b = points[(i + 1) % points.size]
            sum += (a.x * w).toDouble() * (b.y * h) - (b.x * w).toDouble() * (a.y * h)
        }
        return abs(sum) / 2.0
    }

    fun formatLength(meters: Double): String = when {
        meters < 1.0 -> String.format(Locale("es", "PE"), "%.1f cm", meters * 100)
        else -> String.format(Locale("es", "PE"), "%.2f m", meters)
    }

    fun formatArea(m2: Double): String = String.format(Locale("es", "PE"), "%.2f m²", m2)

    fun encode(points: List<NPoint>): String = points.joinToString(";") { "${it.x},${it.y}" }

    fun decode(s: String): List<NPoint> = s.split(';').mapNotNull { part ->
        val xy = part.split(',')
        if (xy.size == 2) xy[0].toFloatOrNull()?.let { x -> xy[1].toFloatOrNull()?.let { y -> NPoint(x, y) } } else null
    }
}
