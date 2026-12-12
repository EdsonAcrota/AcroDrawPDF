package com.acrodraw.pdf.data.annot

import com.acrodraw.pdf.data.db.AnnotationType
import com.acrodraw.pdf.data.measure.NPoint
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** Punto en unidades de dibujo (píxeles de la vista, de la imagen o del SVG). */
data class DPoint(val x: Float, val y: Float)

/**
 * Lo que hay que dibujar para una anotación: trazos abiertos o cerrados y, en la flecha,
 * la punta rellena. Todo en unidades de dibujo para una página de [w]×[h].
 */
class AnnotShape(
    val strokes: List<List<DPoint>>,
    val closed: Boolean,
    val head: List<DPoint>?,
    val strokeWidth: Float,
)

/**
 * Geometría común de las anotaciones: la usan el visor, los informes PDF/HTML y el Excel,
 * así una nube se ve igual en todas partes. Los tamaños son proporcionales a la página.
 */
object AnnotGeometry {
    fun strokeWidth(w: Float, h: Float, weight: Float) = max(w, h) * 0.0022f * weight

    fun textSize(w: Float, h: Float, weight: Float) = max(w, h) * 0.016f * weight

    fun shape(type: AnnotationType, points: List<NPoint>, w: Float, h: Float, weight: Float): AnnotShape? {
        if (points.isEmpty()) return null
        val sw = strokeWidth(w, h, weight)
        val pts = points.map { DPoint(it.x * w, it.y * h) }
        return when (type) {
            AnnotationType.PEN -> if (pts.size < 2) null else AnnotShape(listOf(pts), false, null, sw)
            AnnotationType.TEXT -> null
            AnnotationType.RECT -> {
                if (pts.size < 2) return null
                AnnotShape(listOf(rectCorners(pts[0], pts.last())), true, null, sw)
            }
            AnnotationType.CLOUD -> {
                if (pts.size < 2) return null
                AnnotShape(listOf(cloud(pts[0], pts.last(), max(w, h) * 0.022f)), true, null, sw)
            }
            AnnotationType.ARROW -> {
                if (pts.size < 2) return null
                val a = pts[0]
                val b = pts.last()
                val len = hypot(b.x - a.x, b.y - a.y)
                if (len < 1e-3f) return null
                val ux = (b.x - a.x) / len
                val uy = (b.y - a.y) / len
                val hl = min(sw * 6f, len * 0.6f)
                val base = DPoint(b.x - ux * hl, b.y - uy * hl)
                val head = listOf(
                    b,
                    DPoint(base.x - uy * hl * 0.5f, base.y + ux * hl * 0.5f),
                    DPoint(base.x + uy * hl * 0.5f, base.y - ux * hl * 0.5f),
                )
                AnnotShape(listOf(listOf(a, base)), false, head, sw)
            }
        }
    }

    private fun rectCorners(a: DPoint, b: DPoint): List<DPoint> {
        val l = min(a.x, b.x); val r = max(a.x, b.x)
        val t = min(a.y, b.y); val bt = max(a.y, b.y)
        return listOf(DPoint(l, t), DPoint(r, t), DPoint(r, bt), DPoint(l, bt))
    }

    /** Contorno de nube: el rectángulo recorrido en sentido horario con arcos hacia afuera. */
    fun cloud(a: DPoint, b: DPoint, bump: Float): List<DPoint> {
        val c = rectCorners(a, b)
        val out = mutableListOf<DPoint>()
        val minSide = min(c[1].x - c[0].x, c[2].y - c[1].y)
        val d = bump.coerceAtMost(max(minSide / 2f, 1f)).coerceAtLeast(1f)
        for (i in 0 until 4) {
            val s = c[i]
            val e = c[(i + 1) % 4]
            val len = hypot(e.x - s.x, e.y - s.y)
            if (len < 1e-3f) continue
            val n = max(1, (len / d).roundToInt())
            val dx = (e.x - s.x) / len
            val dy = (e.y - s.y) / len
            // Normal hacia afuera para el recorrido horario con el eje y hacia abajo.
            val nx = dy
            val ny = -dx
            val seg = len / n
            val r = seg / 2f
            for (k in 0 until n) {
                val mx = s.x + dx * (k * seg + r)
                val my = s.y + dy * (k * seg + r)
                for (j in 0..10) {
                    if (out.isNotEmpty() && j == 0) continue
                    val t = PI * j / 10
                    val ct = cos(t).toFloat()
                    val st = sin(t).toFloat()
                    out += DPoint(mx - dx * r * ct + nx * r * st, my - dy * r * ct + ny * r * st)
                }
            }
        }
        return out
    }

    /** Caja aproximada del texto (sin medir la fuente): para tocarlo y para el fondo en SVG. */
    fun textBox(anchor: DPoint, text: String, size: Float): Pair<DPoint, DPoint> {
        val lines = text.lines().ifEmpty { listOf("") }
        val width = lines.maxOf { it.length } * size * 0.56f + size * 0.6f
        val height = lines.size * size * 1.25f + size * 0.4f
        return anchor to DPoint(anchor.x + width, anchor.y + height)
    }

    /** true si [p] toca la anotación, con tolerancia [tol] en unidades de dibujo. */
    fun hit(type: AnnotationType, points: List<NPoint>, text: String, weight: Float, w: Float, h: Float, p: DPoint, tol: Float): Boolean {
        if (type == AnnotationType.TEXT) {
            val a = points.firstOrNull() ?: return false
            val (tl, br) = textBox(DPoint(a.x * w, a.y * h), text, textSize(w, h, weight))
            return p.x in (tl.x - tol)..(br.x + tol) && p.y in (tl.y - tol)..(br.y + tol)
        }
        val s = shape(type, points, w, h, weight) ?: return false
        val lines = s.strokes.map { if (s.closed && it.size > 2) it + it.first() else it } + listOfNotNull(s.head)
        return lines.any { line -> line.zipWithNext().any { (a, b) -> segDist(p, a, b) <= tol + s.strokeWidth } }
    }

    private fun segDist(p: DPoint, a: DPoint, b: DPoint): Float {
        val vx = b.x - a.x
        val vy = b.y - a.y
        val l2 = vx * vx + vy * vy
        val t = if (l2 <= 0f) 0f else (((p.x - a.x) * vx + (p.y - a.y) * vy) / l2).coerceIn(0f, 1f)
        return hypot(p.x - (a.x + t * vx), p.y - (a.y + t * vy))
    }

    /** Reduce los puntos de un trazo a mano alzada: descarta los que están a menos de [minStep]. */
    fun simplify(points: List<NPoint>, minStep: Float): List<NPoint> {
        if (points.size < 3) return points
        val out = mutableListOf(points.first())
        for (p in points.drop(1).dropLast(1)) {
            val q = out.last()
            if (hypot(p.x - q.x, p.y - q.y) >= minStep) out += p
        }
        out += points.last()
        return out
    }
}
