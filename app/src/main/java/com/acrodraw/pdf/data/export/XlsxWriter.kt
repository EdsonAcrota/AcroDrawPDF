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

class Sheet(val name: String, val header: List<String>, val widths: List<Int>, val rows: List<List<Cell>>)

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
<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
<Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>
${sheets.indices.joinToString("\n") { """<Override PartName="/xl/worksheets/sheet${it + 1}.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>""" }}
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
            sheets.forEachIndexed { i, s ->
                zip.putNextEntry(ZipEntry("xl/worksheets/sheet${i + 1}.xml"))
                val w = zip.bufferedWriter(Charsets.UTF_8)
                writeSheet(s, w)
                w.flush()
                zip.closeEntry()
            }
        }
    }

    private fun writeSheet(s: Sheet, w: java.io.Writer) {
        val lastCol = column(maxOf(s.header.size, 1) - 1)
        w.write("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        w.write("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
        w.write("""<sheetViews><sheetView workbookViewId="0"><pane ySplit="1" topLeftCell="A2" activePane="bottomLeft" state="frozen"/></sheetView></sheetViews>""")
        w.write("<cols>")
        s.header.indices.forEach { c ->
            w.write("""<col min="${c + 1}" max="${c + 1}" width="${s.widths.getOrElse(c) { 14 }}" customWidth="1"/>""")
        }
        w.write("</cols><sheetData>")
        writeRow(w, 1, s.header.map { Cell.Text(it) }, header = true)
        s.rows.forEachIndexed { r, row -> writeRow(w, r + 2, row, header = false) }
        w.write("</sheetData>")
        w.write("""<autoFilter ref="A1:$lastCol${s.rows.size + 1}"/>""")
        w.write("</worksheet>")
    }

    private fun writeRow(w: java.io.Writer, r: Int, cells: List<Cell>, header: Boolean) {
        w.write("""<row r="$r">""")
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
