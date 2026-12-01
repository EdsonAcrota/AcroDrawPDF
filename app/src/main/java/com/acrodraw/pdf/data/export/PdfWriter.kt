package com.acrodraw.pdf.data.export

import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.nio.charset.Charset
import java.text.Normalizer
import java.util.Locale
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream

/**
 * Escritor de PDF mínimo que va escribiendo al archivo a medida que avanza: las imágenes
 * (JPEG tal cual) y cada página se vuelcan apenas se terminan, así que la memoria usada no
 * crece con el tamaño del informe. Usa las fuentes estándar Helvetica (sin incrustar).
 *
 * Coordenadas en puntos PDF con origen arriba a la izquierda (se invierten al escribir).
 */
class PdfWriter(output: OutputStream) {
    private val out = CountingStream(output)
    private val offsets = mutableMapOf<Int, Long>()
    private val pageIds = mutableListOf<Int>()
    private var nextId = 1
    private var imageCount = 0

    private val catalogId = reserve()
    private val pagesId = reserve()
    private val fontRegular = reserve()
    private val fontBold = reserve()
    private val gsAlpha = reserve()

    init {
        out.write("%PDF-1.4\n%âãÏÓ\n".toByteArray(Charsets.ISO_8859_1))
        obj(fontRegular, "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>")
        obj(fontBold, "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold /Encoding /WinAnsiEncoding >>")
        obj(gsAlpha, "<< /Type /ExtGState /ca 0.22 /CA 1 >>")
    }

    class Image internal constructor(val name: String, internal val id: Int, val width: Int, val height: Int)

    /** Añade una imagen JPEG (bytes del archivo tal cual). */
    fun addJpeg(bytes: ByteArray, width: Int, height: Int): Image {
        val id = reserve()
        val name = "Im${++imageCount}"
        begin(id)
        write("<< /Type /XObject /Subtype /Image /Width $width /Height $height /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length ${bytes.size} >>\nstream\n")
        out.write(bytes)
        write("\nendstream\nendobj\n")
        return Image(name, id, width, height)
    }

    fun page(width: Float, height: Float, draw: Page.() -> Unit) {
        val page = startPage(width, height)
        page.draw()
        finishPage(page)
    }

    fun startPage(width: Float, height: Float) = Page(width, height)

    fun finishPage(page: Page) {
        val width = page.width
        val height = page.height
        val content = deflate(page.content.toString().toByteArray(Charsets.ISO_8859_1))
        val contentId = reserve()
        begin(contentId)
        write("<< /Length ${content.size} /Filter /FlateDecode >>\nstream\n")
        out.write(content)
        write("\nendstream\nendobj\n")
        val xobjects = page.images.joinToString(" ") { "/${it.name} ${it.id} 0 R" }
        val pageId = reserve()
        obj(
            pageId,
            "<< /Type /Page /Parent $pagesId 0 R /MediaBox [0 0 ${n(width)} ${n(height)}] " +
                "/Resources << /Font << /F1 $fontRegular 0 R /F2 $fontBold 0 R >> /ExtGState << /GA $gsAlpha 0 R >> " +
                "/XObject << $xobjects >> >> /Contents $contentId 0 R >>",
        )
        pageIds += pageId
    }

    val pageCount: Int get() = pageIds.size

    fun close(title: String) {
        obj(pagesId, "<< /Type /Pages /Kids [${pageIds.joinToString(" ") { "$it 0 R" }}] /Count ${pageIds.size} >>")
        obj(catalogId, "<< /Type /Catalog /Pages $pagesId 0 R >>")
        val infoId = reserve()
        obj(infoId, "<< /Title (${escape(title)}) /Producer (AcroDrawPDF) >>")
        val xref = out.count
        val size = nextId
        val sb = StringBuilder("xref\n0 $size\n0000000000 65535 f \n")
        for (i in 1 until size) sb.append(String.format(Locale.US, "%010d 00000 n \n", offsets[i] ?: 0L))
        sb.append("trailer\n<< /Size $size /Root $catalogId 0 R /Info $infoId 0 R >>\nstartxref\n$xref\n%%EOF\n")
        write(sb.toString())
        out.flush()
    }

    inner class Page(val width: Float, val height: Float) {
        internal val content = StringBuilder()
        internal val images = mutableSetOf<Image>()
        private fun y(v: Float) = height - v

        fun image(img: Image, x: Float, top: Float, w: Float, h: Float) {
            images += img
            content.append("q ${n(w)} 0 0 ${n(h)} ${n(x)} ${n(y(top + h))} cm /${img.name} Do Q\n")
        }

        fun fillRect(x: Float, top: Float, w: Float, h: Float, color: Int) {
            content.append("${rgb(color)} rg ${n(x)} ${n(y(top + h))} ${n(w)} ${n(h)} re f\n")
        }

        fun strokeRect(x: Float, top: Float, w: Float, h: Float, color: Int, lineWidth: Float = 0.5f) {
            content.append("${rgb(color)} RG ${n(lineWidth)} w ${n(x)} ${n(y(top + h))} ${n(w)} ${n(h)} re S\n")
        }

        fun line(x1: Float, y1: Float, x2: Float, y2: Float, color: Int, lineWidth: Float = 0.5f) {
            content.append("${rgb(color)} RG ${n(lineWidth)} w 1 J ${n(x1)} ${n(y(y1))} m ${n(x2)} ${n(y(y2))} l S\n")
        }

        /** Polilínea o polígono; con [fillAlpha] el relleno sale translúcido. */
        fun path(points: List<Pair<Float, Float>>, color: Int, lineWidth: Float, closed: Boolean, fillAlpha: Boolean = false) {
            if (points.size < 2) return
            val p = StringBuilder()
            points.forEachIndexed { i, (px, py) -> p.append("${n(px)} ${n(y(py))} ${if (i == 0) "m" else "l"} ") }
            if (closed) p.append("h ")
            if (fillAlpha) content.append("q /GA gs ${rgb(color)} rg $p f Q\n")
            content.append("${rgb(color)} RG ${n(lineWidth)} w 1 J 1 j $p S\n")
        }

        fun circle(cx: Float, cy: Float, r: Float, fill: Int, stroke: Int? = null, lineWidth: Float = 1f) {
            val k = 0.5523f * r
            val y0 = y(cy)
            val c = "${n(cx + r)} ${n(y0)} m " +
                "${n(cx + r)} ${n(y0 + k)} ${n(cx + k)} ${n(y0 + r)} ${n(cx)} ${n(y0 + r)} c " +
                "${n(cx - k)} ${n(y0 + r)} ${n(cx - r)} ${n(y0 + k)} ${n(cx - r)} ${n(y0)} c " +
                "${n(cx - r)} ${n(y0 - k)} ${n(cx - k)} ${n(y0 - r)} ${n(cx)} ${n(y0 - r)} c " +
                "${n(cx + k)} ${n(y0 - r)} ${n(cx + r)} ${n(y0 - k)} ${n(cx + r)} ${n(y0)} c h "
            if (stroke != null) content.append("${rgb(fill)} rg ${rgb(stroke)} RG ${n(lineWidth)} w $c B\n")
            else content.append("${rgb(fill)} rg $c f\n")
        }

        /** Texto con la línea base en [baseline]. */
        fun text(x: Float, baseline: Float, size: Float, s: String, color: Int = 0xFF000000.toInt(), bold: Boolean = false) {
            content.append("BT /${if (bold) "F2" else "F1"} ${n(size)} Tf ${rgb(color)} rg ${n(x)} ${n(y(baseline))} Td (${escape(s)}) Tj ET\n")
        }

        fun textCentered(cx: Float, baseline: Float, size: Float, s: String, color: Int, bold: Boolean = false) =
            text(cx - TextMetrics.width(s, size, bold) / 2, baseline, size, s, color, bold)
    }

    private fun reserve() = nextId++
    private fun begin(id: Int) { offsets[id] = out.count; write("$id 0 obj\n") }
    private fun obj(id: Int, body: String) { begin(id); write("$body\nendobj\n") }
    private fun write(s: String) = out.write(s.toByteArray(Charsets.ISO_8859_1))

    private class CountingStream(val target: OutputStream) : OutputStream() {
        var count = 0L
        override fun write(b: Int) { target.write(b); count++ }
        override fun write(b: ByteArray, off: Int, len: Int) { target.write(b, off, len); count += len }
        override fun flush() = target.flush()
    }

    companion object {
        private val WIN_ANSI: Charset = runCatching { Charset.forName("windows-1252") }.getOrDefault(Charsets.ISO_8859_1)

        fun n(v: Float): String {
            val r = Math.round(v * 100) / 100.0
            return if (r == Math.floor(r)) r.toLong().toString() else String.format(Locale.US, "%.2f", r)
        }

        fun rgb(argb: Int): String {
            val r = (argb shr 16 and 0xFF) / 255f
            val g = (argb shr 8 and 0xFF) / 255f
            val b = (argb and 0xFF) / 255f
            return "${n(r)} ${n(g)} ${n(b)}"
        }

        /** Texto codificado en WinAnsi y escapado para un literal PDF. */
        fun escape(s: String): String {
            val encoder = WIN_ANSI.newEncoder()
            val sb = StringBuilder()
            for (ch in s) {
                val c = when {
                    ch == '\n' || ch == '\r' || ch == '\t' -> ' '
                    encoder.canEncode(ch) -> ch
                    else -> Normalizer.normalize(ch.toString(), Normalizer.Form.NFD).firstOrNull()?.takeIf { encoder.canEncode(it) } ?: '?'
                }
                val bytes = c.toString().toByteArray(WIN_ANSI)
                for (b in bytes) {
                    when (val v = b.toInt() and 0xFF) {
                        '('.code, ')'.code, '\\'.code -> sb.append('\\').append(v.toChar())
                        else -> sb.append(v.toChar())
                    }
                }
            }
            return sb.toString()
        }

        private fun deflate(bytes: ByteArray): ByteArray {
            val bos = ByteArrayOutputStream(bytes.size / 3 + 64)
            DeflaterOutputStream(bos, Deflater(Deflater.BEST_COMPRESSION)).use { it.write(bytes) }
            return bos.toByteArray()
        }
    }
}

/** Anchos de Helvetica (en milésimas del tamaño) para cortar líneas sin Android. */
object TextMetrics {
    private const val ASCII =
        "278,278,355,556,556,889,667,191,333,333,389,584,278,333,278,278,556,556,556,556,556,556,556,556,556,556," +
            "278,278,584,584,584,556,1015,667,667,722,722,667,611,778,722,278,500,667,556,833,722,778,667,778,722,667," +
            "611,722,667,944,667,667,611,278,278,278,469,556,333,556,556,500,556,556,278,556,556,222,222,500,222,833," +
            "556,556,556,556,333,500,278,556,500,722,500,500,500,334,260,334,584"
    private val widths = ASCII.split(',').map { it.toInt() }

    private fun charWidth(c: Char): Int {
        val base = if (c.code in 32..126) c else Normalizer.normalize(c.toString(), Normalizer.Form.NFD).firstOrNull() ?: c
        return if (base.code in 32..126) widths[base.code - 32] else 556
    }

    fun width(s: String, size: Float, bold: Boolean = false): Float =
        s.sumOf { charWidth(it) } * size / 1000f * (if (bold) 1.08f else 1f)

    /** Corta el texto en líneas que caben en [maxWidth], respetando saltos de línea. */
    fun wrap(s: String, size: Float, maxWidth: Float, bold: Boolean = false): List<String> = buildList {
        for (paragraph in s.split('\n')) {
            var line = ""
            for (word in paragraph.split(' ')) {
                val candidate = if (line.isEmpty()) word else "$line $word"
                if (width(candidate, size, bold) <= maxWidth || line.isEmpty()) {
                    line = candidate
                    // Palabra sola más larga que la línea: se corta a la fuerza.
                    while (width(line, size, bold) > maxWidth && line.length > 1) {
                        var cut = line.length - 1
                        while (cut > 1 && width(line.substring(0, cut), size, bold) > maxWidth) cut--
                        add(line.substring(0, cut))
                        line = line.substring(cut)
                    }
                } else {
                    add(line)
                    line = word
                }
            }
            add(line)
        }
    }
}
