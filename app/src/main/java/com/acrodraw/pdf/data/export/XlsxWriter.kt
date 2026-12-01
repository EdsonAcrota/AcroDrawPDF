package com.acrodraw.pdf.data.export

import java.io.OutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Celda de una hoja: texto o número. */
sealed interface Cell {
    data class Text(val value: String) : Cell
    data class Number(val value: Double, val decimals: Boolean = true) : Cell
}

fun cell(s: String?): Cell = Cell.Text(s.orEmpty())
fun cell(v: Number): Cell = Cell.Number(v.toDouble(), v !is Int && v !is Long)

/**
 * Imagen dentro de una celda. [row] y [col] cuentan desde 0 incluyendo el encabezado.
 * [load] se llama justo al escribir, para tener en memoria una sola imagen a la vez.
 */
class SheetImage(val row: Int, val col: Int, val widthPx: Int, val heightPx: Int, val load: () -> ByteArray?)

class Sheet(
    val name: String,
    val header: List<String>,
    val widths: List<Int>,
    val rows: List<List<Cell>>,
    /** Alto de las filas de datos en puntos (null = automático). */
    val rowHeight: Float? = null,
    val images: List<SheetImage> = emptyList(),
)

/**
 * Escritor de XLSX mínimo (Office Open XML) sin dependencias: encabezado en negrita con
 * fondo, fila congelada, autofiltro y anchos de columna. Se abre en Excel, Google Sheets
 * y LibreOffice.
 */
object XlsxWriter {
    fun write(sheets: List<Sheet>, output: OutputStream) {
        ZipOutputStream(output).use { zip ->
            fun put(path: String, content: String) {
                zip.putNextEntry(ZipEntry(path))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            put(
                "[Content_Types].xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
<Default Extension="xml" ContentType="application/xml"/>
<Default Extension="jpeg" ContentType="image/jpeg"/>
<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
<Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>
${sheets.indices.joinToString("\n") { """<Override PartName="/xl/worksheets/sheet${it + 1}.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>""" }}
${sheets.indices.filter { sheets[it].images.isNotEmpty() }.joinToString("\n") { """<Override PartName="/xl/drawings/drawing${it + 1}.xml" ContentType="application/vnd.openxmlformats-officedocument.drawing+xml"/>""" }}
</Types>""",
            )
            put(
                "_rels/.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>""",
            )
            put(
                "xl/workbook.xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
<sheets>
${sheets.mapIndexed { i, s -> """<sheet name="${xml(sheetName(s.name))}" sheetId="${i + 1}" r:id="rId${i + 1}"/>""" }.joinToString("\n")}
</sheets>
</workbook>""",
            )
            put(
                "xl/_rels/workbook.xml.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
${sheets.indices.joinToString("\n") { """<Relationship Id="rId${it + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet${it + 1}.xml"/>""" }}
<Relationship Id="rId${sheets.size + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
</Relationships>""",
            )
            put("xl/styles.xml", STYLES)
            var media = 0
            sheets.forEachIndexed { i, s ->
                val hasDrawing = s.images.isNotEmpty()
                zip.putNextEntry(ZipEntry("xl/worksheets/sheet${i + 1}.xml"))
                val w = zip.bufferedWriter(Charsets.UTF_8)
                writeSheet(s, w, hasDrawing)
                w.flush()
                zip.closeEntry()
                if (!hasDrawing) return@forEachIndexed
                put(
                    "xl/worksheets/_rels/sheet${i + 1}.xml.rels",
                    """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/drawing" Target="../drawings/drawing${i + 1}.xml"/>
</Relationships>""",
                )
                // Imágenes una a una; las que no cargan se omiten.
                val placed = mutableListOf<Pair<SheetImage, Int>>()
                for (img in s.images) {
                    val bytes = runCatching { img.load() }.getOrNull() ?: continue
                    media++
                    zip.putNextEntry(ZipEntry("xl/media/image$media.jpeg"))
                    zip.write(bytes)
                    zip.closeEntry()
                    placed += img to media
                }
                put("xl/drawings/_rels/drawing${i + 1}.xml.rels", buildString {
                    append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""")
                    placed.forEachIndexed { k, (_, m) ->
                        append("""<Relationship Id="rId${k + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="../media/image$m.jpeg"/>""")
                    }
                    append("</Relationships>")
                })
                put("xl/drawings/drawing${i + 1}.xml", buildString {
                    append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
                    append("""<xdr:wsDr xmlns:xdr="http://schemas.openxmlformats.org/drawingml/2006/spreadsheetDrawing" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">""")
                    placed.forEachIndexed { k, (img, _) ->
                        val cx = img.widthPx.toLong() * EMU_PER_PX
                        val cy = img.heightPx.toLong() * EMU_PER_PX
                        append("""<xdr:oneCellAnchor><xdr:from><xdr:col>${img.col}</xdr:col><xdr:colOff>$PAD</xdr:colOff><xdr:row>${img.row}</xdr:row><xdr:rowOff>$PAD</xdr:rowOff></xdr:from>""")
                        append("""<xdr:ext cx="$cx" cy="$cy"/><xdr:pic><xdr:nvPicPr><xdr:cNvPr id="${k + 2}" name="Imagen ${k + 1}"/><xdr:cNvPicPr><a:picLocks noChangeAspect="1"/></xdr:cNvPicPr></xdr:nvPicPr>""")
                        append("""<xdr:blipFill><a:blip r:embed="rId${k + 1}"/><a:stretch><a:fillRect/></a:stretch></xdr:blipFill>""")
                        append("""<xdr:spPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="$cx" cy="$cy"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom></xdr:spPr></xdr:pic><xdr:clientData/></xdr:oneCellAnchor>""")
                    }
                    append("</xdr:wsDr>")
                })
            }
        }
    }

    private const val EMU_PER_PX = 9525
    private const val PAD = 38100 // 4 px

    private fun writeSheet(s: Sheet, w: java.io.Writer, hasDrawing: Boolean) {
        val lastCol = column(maxOf(s.header.size, 1) - 1)
        w.write("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        w.write("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">""")
        w.write("""<sheetViews><sheetView workbookViewId="0"><pane ySplit="1" topLeftCell="A2" activePane="bottomLeft" state="frozen"/></sheetView></sheetViews>""")
        w.write("<cols>")
        s.header.indices.forEach { c ->
            w.write("""<col min="${c + 1}" max="${c + 1}" width="${s.widths.getOrElse(c) { 14 }}" customWidth="1"/>""")
        }
        w.write("</cols><sheetData>")
        writeRow(w, 1, s.header.map { Cell.Text(it) }, header = true)
        s.rows.forEachIndexed { r, row -> writeRow(w, r + 2, row, header = false, height = s.rowHeight) }
        w.write("</sheetData>")
        w.write("""<autoFilter ref="A1:$lastCol${s.rows.size + 1}"/>""")
        if (hasDrawing) w.write("""<drawing r:id="rId1"/>""")
        w.write("</worksheet>")
    }

    private fun writeRow(w: java.io.Writer, r: Int, cells: List<Cell>, header: Boolean, height: Float? = null) {
        w.write(if (height != null) """<row r="$r" ht="$height" customHeight="1">""" else """<row r="$r">""")
        cells.forEachIndexed { c, cell ->
            val ref = "${column(c)}$r"
            when (cell) {
                is Cell.Text -> if (cell.value.isNotEmpty() || header) {
                    val style = if (header) 1 else 3
                    w.write("""<c r="$ref" t="inlineStr" s="$style"><is><t xml:space="preserve">${xml(cell.value)}</t></is></c>""")
                }
                is Cell.Number -> {
                    val v = if (cell.decimals) String.format(Locale.US, "%.4f", cell.value) else cell.value.toLong().toString()
                    w.write("""<c r="$ref" s="${if (cell.decimals) 2 else 0}"><v>$v</v></c>""")
                }
            }
        }
        w.write("</row>")
    }

    /** A, B, …, Z, AA, AB… */
    fun column(index: Int): String {
        var i = index
        val sb = StringBuilder()
        do {
            sb.insert(0, ('A' + i % 26))
            i = i / 26 - 1
        } while (i >= 0)
        return sb.toString()
    }

    private fun sheetName(s: String) = s.replace(Regex("""[\\/?*\[\]:]"""), " ").take(31).ifBlank { "Hoja" }

    fun xml(s: String): String = buildString {
        for (ch in s) {
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\n', '\t' -> append(ch)
                else -> if (ch.code >= 0x20) append(ch)
            }
        }
    }

    private const val STYLES = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
<numFmts count="1"><numFmt numFmtId="164" formatCode="#,##0.00"/></numFmts>
<fonts count="2"><font><sz val="11"/><name val="Calibri"/></font><font><b/><sz val="11"/><color rgb="FFFFFFFF"/><name val="Calibri"/></font></fonts>
<fills count="3"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill><fill><patternFill patternType="solid"><fgColor rgb="FF1F4E8C"/><bgColor indexed="64"/></patternFill></fill></fills>
<borders count="1"><border><left/><right/><top/><bottom/><diagonal/></border></borders>
<cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
<cellXfs count="4">
<xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>
<xf numFmtId="0" fontId="1" fillId="2" borderId="0" xfId="0" applyFont="1" applyFill="1"><alignment vertical="center"/></xf>
<xf numFmtId="164" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1"/>
<xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0" applyAlignment="1"><alignment vertical="top" wrapText="1"/></xf>
</cellXfs>
<cellStyles count="1"><cellStyle name="Normal" xfId="0" builtinId="0"/></cellStyles>
</styleSheet>"""
}
