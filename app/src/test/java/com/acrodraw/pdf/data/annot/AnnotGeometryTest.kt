package com.acrodraw.pdf.data.annot

import com.acrodraw.pdf.data.db.AnnotationType
import com.acrodraw.pdf.data.measure.NPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AnnotGeometryTest {
    private val a = NPoint(0.2f, 0.2f)
    private val b = NPoint(0.6f, 0.5f)

    @Test
    fun cloudStaysAroundTheRectangle() {
        val s = AnnotGeometry.shape(AnnotationType.CLOUD, listOf(a, b), 1000f, 700f, 1f)!!
        val pts = s.strokes.single()
        assertTrue(pts.size > 40)
        // Los arcos salen hacia afuera, nunca hacia dentro del rectángulo.
        val bump = 1000f * 0.022f
        assertTrue(pts.all { it.x >= 200f - bump && it.x <= 600f + bump && it.y >= 140f - bump && it.y <= 350f + bump })
        assertTrue(pts.none { it.x > 230f && it.x < 570f && it.y > 170f && it.y < 320f })
    }

    @Test
    fun arrowHasHeadAtTheEnd() {
        val s = AnnotGeometry.shape(AnnotationType.ARROW, listOf(a, b), 1000f, 1000f, 1f)!!
        val head = s.head!!
        assertEquals(600f, head[0].x, 0.01f)
        assertEquals(500f, head[0].y, 0.01f)
    }

    @Test
    fun hitFindsLinesAndText() {
        assertTrue(AnnotGeometry.hit(AnnotationType.RECT, listOf(a, b), "", 1f, 1000f, 1000f, DPoint(400f, 201f), 5f))
        assertFalse(AnnotGeometry.hit(AnnotationType.RECT, listOf(a, b), "", 1f, 1000f, 1000f, DPoint(400f, 350f), 5f))
        assertTrue(AnnotGeometry.hit(AnnotationType.TEXT, listOf(a), "Hola", 1f, 1000f, 1000f, DPoint(205f, 205f), 5f))
    }

    @Test
    fun simplifyKeepsEnds() {
        val pts = (0..100).map { NPoint(it / 1000f, 0f) }
        val out = AnnotGeometry.simplify(pts, 0.01f)
        assertEquals(pts.first(), out.first())
        assertEquals(pts.last(), out.last())
        assertTrue(out.size < 20)
    }
}
