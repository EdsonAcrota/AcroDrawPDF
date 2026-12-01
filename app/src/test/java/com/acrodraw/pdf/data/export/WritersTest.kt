package com.acrodraw.pdf.data.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

class WritersTest {
    @Test
    fun pdfXrefPointsToObjects() {
        val bos = ByteArrayOutputStream()
        val pdf = PdfWriter(bos)
        // JPEG mínimo falso: el escritor no lo decodifica, solo lo incrusta.
        val img = pdf.addJpeg(byteArrayOf(1, 2, 3), 1, 1)
        pdf.page(595f, 842f) {
            text(36f, 50f, 12f, "Observación (ñandú) \\ prueba", bold = true)
            circle(100f, 100f, 7f, 0xFFD93F3F.toInt(), 0xFFFFFFFF.toInt())
            path(listOf(10f to 10f, 50f to 10f, 50f to 50f), 0xFFE07A1F.toInt(), 1f, closed = true, fillAlpha = true)
            image(img, 10f, 10f, 100f, 100f)
        }
        pdf.close("Prueba")
        val bytes = bos.toByteArray()
        val text = String(bytes, Charsets.ISO_8859_1)
        assertTrue(text.startsWith("%PDF-1.4"))
        assertTrue(text.trimEnd().endsWith("%%EOF"))
        val startxref = Regex("startxref\\n(\\d+)").find(text)!!.groupValues[1].toInt()
        assertTrue(text.substring(startxref).startsWith("xref"))
        val entries = Regex("(\\d{10}) 00000 n ").findAll(text.substring(startxref)).map { it.groupValues[1].toInt() }.toList()
        entries.forEachIndexed { i, off ->
            assertTrue("objeto ${i + 1}", text.substring(off).startsWith("${i + 1} 0 obj"))
        }
        assertEquals(1, pdf.pageCount)
    }

    @Test
    fun escapesAndEncodesSpanish() {
        assertEquals("a\\(b\\)\\\\", PdfWriter.escape("a(b)\\"))
        val e = PdfWriter.escape("ñ²·→")
        assertEquals(0xF1, e[0].code)
        assertEquals(0xB2, e[1].code)
        assertEquals(0xB7, e[2].code)
        assertEquals('?', e[3])
    }

    @Test
    fun wrapsText() {
        val lines = TextMetrics.wrap("uno dos tres cuatro cinco seis siete ocho", 10f, 60f)
        assertTrue(lines.size > 1)
        lines.forEach { assertTrue(it, TextMetrics.width(it, 10f) <= 60f) }
        assertEquals(listOf("a", "b"), TextMetrics.wrap("a\nb", 10f, 100f))
    }

    @Test
    fun xlsxHasAllParts() {
        val bos = ByteArrayOutputStream()
        XlsxWriter.write(
            listOf(Sheet("Observaciones", listOf("A", "B"), listOf(10, 10), listOf(listOf(cell("x<y&z"), cell(2.5))))),
            bos,
        )
        val names = mutableMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(bos.toByteArray())).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                names[e.name] = zip.readBytes().toString(Charsets.UTF_8)
            }
        }
        assertTrue(names.keys.containsAll(listOf("[Content_Types].xml", "_rels/.rels", "xl/workbook.xml", "xl/styles.xml", "xl/worksheets/sheet1.xml")))
        val sheet = names.getValue("xl/worksheets/sheet1.xml")
        assertTrue(sheet.contains("x&lt;y&amp;z"))
        assertTrue(sheet.contains("<v>2.5000</v>"))
    }

    @Test
    fun xlsxEmbedsImages() {
        val bos = ByteArrayOutputStream()
        val img = SheetImage(1, 2, 100, 80) { byteArrayOf(9, 9, 9) }
        val missing = SheetImage(1, 3, 100, 80) { null }
        XlsxWriter.write(listOf(Sheet("Fichas", listOf("A", "B", "Foto", "Foto 2"), listOf(10, 10, 20, 20), listOf(listOf(cell("x"))), 110f, listOf(img, missing))), bos)
        val names = mutableMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(bos.toByteArray())).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                names[e.name] = zip.readBytes().toString(Charsets.ISO_8859_1)
            }
        }
        assertTrue(names.containsKey("xl/media/image1.jpeg"))
        assertTrue(!names.containsKey("xl/media/image2.jpeg"))
        assertTrue(names.getValue("xl/worksheets/sheet1.xml").contains("<drawing r:id=\"rId1\"/>"))
        assertTrue(names.getValue("xl/worksheets/sheet1.xml").contains("ht=\"110.0\""))
        assertEquals(1, Regex("oneCellAnchor>").findAll(names.getValue("xl/drawings/drawing1.xml")).count() / 2)
    }

    @Test
    fun columnNames() {
        assertEquals("A", XlsxWriter.column(0))
        assertEquals("Z", XlsxWriter.column(25))
        assertEquals("AA", XlsxWriter.column(26))
        assertEquals("AZ", XlsxWriter.column(51))
        assertEquals("BA", XlsxWriter.column(52))
    }
}
