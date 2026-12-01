package com.acrodraw.pdf.data.measure

import org.junit.Assert.assertEquals
import org.junit.Test

class MeasureMathTest {
    // Hoja A3 horizontal: 1190.55 x 841.89 pt
    private val w = 1190.55f
    private val h = 841.89f

    @Test
    fun ratio_1_100_gives_one_meter_per_centimeter_of_paper() {
        val mpp = MeasureMath.metersPerPointFromRatio(100.0)
        // 1 cm de papel = 28.3465 pt -> 1 m real
        assertEquals(1.0, 28.3465 * mpp, 1e-3)
        assertEquals(100.0, MeasureMath.ratioOf(mpp), 1e-9)
    }

    @Test
    fun two_point_calibration_reproduces_known_distance() {
        val a = NPoint(0.1f, 0.5f)
        val b = NPoint(0.6f, 0.5f)
        val mpp = MeasureMath.metersPerPointFromTwoPoints(a, b, w, h, 12.0)!!
        assertEquals(12.0, MeasureMath.distancePt(a, b, w, h) * mpp, 1e-6)
    }

    @Test
    fun square_area_and_perimeter() {
        // Cuadrado de 100 x 100 pt
        val sq = listOf(
            NPoint(0f, 0f), NPoint(100f / w, 0f), NPoint(100f / w, 100f / h), NPoint(0f, 100f / h),
        )
        assertEquals(10_000.0, MeasureMath.areaPt2(sq, w, h), 0.5)
        assertEquals(400.0, MeasureMath.lengthPt(sq, w, h, closed = true), 0.01)
        assertEquals(300.0, MeasureMath.lengthPt(sq, w, h), 0.01)
    }

    @Test
    fun encode_decode_roundtrip() {
        val pts = listOf(NPoint(0.25f, 0.5f), NPoint(0.75f, 0.125f))
        assertEquals(pts, MeasureMath.decode(MeasureMath.encode(pts)))
    }
}
