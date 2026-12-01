package com.acrodraw.pdf.data.export

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.acrodraw.pdf.data.db.CustomFieldEntity
import com.acrodraw.pdf.data.db.DocumentEntity
import com.acrodraw.pdf.data.db.ExportDao
import com.acrodraw.pdf.data.db.FieldType
import com.acrodraw.pdf.data.db.MeasurementEntity
import com.acrodraw.pdf.data.db.MeasurementType
import com.acrodraw.pdf.data.db.PageEntity
import com.acrodraw.pdf.data.db.PageScaleEntity
import com.acrodraw.pdf.data.db.PhotoEntity
import com.acrodraw.pdf.data.db.PinEntity
import com.acrodraw.pdf.data.db.PinStatus
import com.acrodraw.pdf.data.db.ProjectEntity
import com.acrodraw.pdf.data.db.SpecialtyEntity
import com.acrodraw.pdf.data.measure.MeasureMath
import com.acrodraw.pdf.data.pdf.PdfDocumentRenderer
import com.acrodraw.pdf.ui.theme.label
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

enum class ExportKind(val label: String) { PDF("Informe PDF"), EXCEL("Excel"), ZIP("Paquete ZIP") }

/** Todo lo de un proyecto, leído de una vez y ordenado como el árbol de carpetas. */
class ExportData(
    val project: ProjectEntity,
    val folders: Map<String, SpecialtyEntity>,
    val documents: List<DocumentEntity>,
    val pages: Map<Pair<String, Int>, PageEntity>,
    val pins: Map<String, List<PinEntity>>,
    val photos: Map<String, List<PhotoEntity>>,
    val fields: List<CustomFieldEntity>,
    val values: Map<String, Map<String, String>>,
    val scales: Map<Pair<String, Int>, PageScaleEntity>,
    val measurements: Map<String, List<MeasurementEntity>>,
) {
    fun folderPath(doc: DocumentEntity): String {
        val names = mutableListOf<String>()
        var id = doc.specialtyId
        var guard = 0
        while (id != null && guard++ < 50) {
            val f = folders[id] ?: break
            names.add(0, f.name)
            id = f.parentId
        }
        return names.joinToString(" › ").ifEmpty { "Sin especialidad" }
    }

    val pinCount get() = pins.values.sumOf { it.size }
    val measurementCount get() = measurements.values.sumOf { it.size }
}

/**
 * Genera el informe PDF, el Excel y el ZIP de un proyecto. Pensado para teléfonos con poca
 * memoria: el PDF se escribe por partes al archivo, las fotos se reducen una a una y en el
 * ZIP se copian sin decodificar.
 */
@Singleton
class ProjectExporter @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: ExportDao,
) {
    private val lowRam: Boolean by lazy {
        val am = context.getSystemService(ActivityManager::class.java)
        am == null || am.isLowRamDevice || am.memoryClass <= 256
    }

    suspend fun export(projectId: String, kind: ExportKind, progress: (String) -> Unit): File = withContext(Dispatchers.IO) {
        val data = load(projectId)
        val dir = File(context.cacheDir, "exports").apply { deleteRecursively(); mkdirs() }
        val base = "${safeName(data.project.name)}_${LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE)}"
        when (kind) {
            ExportKind.PDF -> File(dir, "$base.pdf").also { writePdf(data, it, progress) }
            ExportKind.EXCEL -> File(dir, "$base.xlsx").also { progress("Preparando Excel…"); writeExcel(data, it) }
            ExportKind.ZIP -> File(dir, "$base.zip").also { zipFile ->
                val pdf = File(dir, "informe.pdf").also { writePdf(data, it, progress) }
                progress("Preparando Excel…")
                val xlsx = File(dir, "observaciones.xlsx").also { writeExcel(data, it) }
                ZipOutputStream(zipFile.outputStream().buffered()).use { zip ->
                    fun copy(name: String, file: File) {
                        if (!file.exists()) return
                        zip.putNextEntry(ZipEntry(name))
                        file.inputStream().use { it.copyTo(zip) }
                        zip.closeEntry()
                    }
                    copy("$base/informe.pdf", pdf)
                    copy("$base/observaciones.xlsx", xlsx)
                    var n = 0
                    val total = data.photos.values.sumOf { it.size }
                    data.documents.forEach { doc ->
                        data.pins[doc.id].orEmpty().forEach { pin ->
                            data.photos[pin.id].orEmpty().forEachIndexed { k, photo ->
                                progress("Copiando fotos ${++n} de $total…")
                                copy("$base/${photoZipName(doc, pin, k)}", File(photo.filePath))
                            }
                        }
                    }
                }
                pdf.delete()
                xlsx.delete()
            }
        }
    }

    private suspend fun load(projectId: String): ExportData {
        val project = checkNotNull(dao.project(projectId)) { "Proyecto no encontrado" }
        val folders = dao.specialties(projectId)
        val byId = folders.associateBy { it.id }
        // Orden del árbol: por cada nivel, orden de la carpeta y nombre; sin carpeta al final.
        fun key(doc: DocumentEntity): List<String> {
            val chain = mutableListOf<SpecialtyEntity>()
            var id = doc.specialtyId
            var guard = 0
            while (id != null && guard++ < 50) {
                val f = byId[id] ?: break
                chain.add(0, f)
                id = f.parentId
            }
            if (chain.isEmpty()) return listOf("~")
            return chain.map { "%06d|%s".format(it.sortOrder, it.name.lowercase()) }
        }
        val docs = dao.documents(projectId).sortedWith(
            compareBy<DocumentEntity>({ key(it).joinToString("\u0001") }, { it.name.lowercase() }),
        )
        return ExportData(
            project = project,
            folders = byId,
            documents = docs,
            pages = dao.pages(projectId).associateBy { it.documentId to it.pageIndex },
            pins = dao.pins(projectId).groupBy { it.documentId },
            photos = dao.photos(projectId).groupBy { it.pinId },
            fields = dao.fields(projectId),
            values = dao.values(projectId).groupBy { it.pinId }.mapValues { (_, v) -> v.associate { it.fieldId to it.value } },
            scales = dao.scales(projectId).associateBy { it.documentId to it.pageIndex },
            measurements = dao.measurements(projectId).groupBy { it.documentId },
        )
    }

    // ---------------------------------------------------------------- PDF

    private suspend fun writePdf(data: ExportData, file: File, progress: (String) -> Unit) {
        file.outputStream().buffered(64 * 1024).use { os ->
            val pdf = PdfWriter(os)
            val footer = data.project.name
            val flow = Flow(pdf, footer)
            cover(pdf, data, footer)
            val withContent = data.documents.filter { d -> data.pins[d.id].orEmpty().isNotEmpty() || data.measurements[d.id].orEmpty().isNotEmpty() }
            withContent.forEachIndexed { i, doc ->
                progress("Plano ${i + 1} de ${withContent.size}: ${doc.name}")
                val pins = data.pins[doc.id].orEmpty()
                val measures = data.measurements[doc.id].orEmpty()
                val pageIndices = (pins.map { it.pageIndex } + measures.map { it.pageIndex }).distinct().sorted()
                val renderer = runCatching { PdfDocumentRenderer(File(doc.filePath)) }.getOrNull()
                try {
                    for (pageIndex in pageIndices) {
                        val page = data.pages[doc.id to pageIndex] ?: continue
                        val pagePins = pins.filter { it.pageIndex == pageIndex }.sortedBy { it.number }
                        val pageMeasures = measures.filter { it.pageIndex == pageIndex }
                        flow.finish()
                        val bitmap = planBitmap(renderer, doc, page)
                        try {
                            planPage(pdf, data, doc, page, bitmap, pagePins, pageMeasures, footer)
                            for (pin in pagePins) pinBlock(flow, data, doc, page, pin, bitmap)
                        } finally {
                            bitmap?.recycle()
                        }
                    }
                } finally {
                    renderer?.close()
                }
            }
            measurementTable(flow, data)
            flow.finish()
            if (pdf.pageCount == 0) cover(pdf, data, footer)
            pdf.close("Informe · ${data.project.name}")
        }
    }

    private val pageW = 595f
    private val pageH = 842f
    private val margin = 36f
    private val ink = 0xFF1B1F27.toInt()
    private val muted = 0xFF5F6673.toInt()
    private val brand = 0xFF1F4E8C.toInt()
    private val measureColor = 0xFFE07A1F.toInt()
    private val rule = 0xFFD5D9E0.toInt()

    private fun statusColor(s: PinStatus): Int = when (s) {
        PinStatus.OPEN -> 0xFFD93F3F
        PinStatus.IN_PROGRESS -> 0xFFE59A1A
        PinStatus.RESOLVED -> 0xFF2E9D5B
        PinStatus.DISMISSED -> 0xFF7A808C
    }.toInt()

    private fun drawFooter(p: PdfWriter.Page, footer: String, number: Int) {
        p.line(margin, p.height - 26f, p.width - margin, p.height - 26f, rule)
        p.text(margin, p.height - 14f, 7.5f, "$footer · Informe de observaciones", muted)
        val label = "Página $number"
        p.text(p.width - margin - TextMetrics.width(label, 7.5f), p.height - 14f, 7.5f, label, muted)
    }

    private fun cover(pdf: PdfWriter, data: ExportData, footer: String) = pdf.page(pageW, pageH) {
        fillRect(0f, 0f, width, 210f, brand)
        text(margin, 80f, 11f, "INFORME DE OBSERVACIONES", 0xFFBFD3F0.toInt(), bold = true)
        var y = 118f
        TextMetrics.wrap(data.project.name, 26f, width - 2 * margin, bold = true).take(2).forEach {
            text(margin, y, 26f, it, 0xFFFFFFFF.toInt(), bold = true); y += 30f
        }
        if (data.project.client.isNotBlank()) text(margin, 190f, 11f, data.project.client, 0xFFDDE7F5.toInt())

        y = 250f
        text(margin, y, 9f, "Fecha de emisión: ${LocalDate.now().format(DATE)}", muted)
        y += 14f
        if (data.project.description.isNotBlank()) {
            TextMetrics.wrap(data.project.description, 10f, width - 2 * margin).take(6).forEach { text(margin, y, 10f, it, ink); y += 13f }
        }
        y += 18f
        text(margin, y, 12f, "Resumen", ink, bold = true)
        y += 12f
        val all = data.pins.values.flatten()
        val stats = listOf(
            "Planos" to data.documents.size.toString(),
            "Observaciones" to all.size.toString(),
            "Mediciones" to data.measurementCount.toString(),
            "Fotos" to data.photos.values.sumOf { it.size }.toString(),
        )
        val boxW = (width - 2 * margin - 3 * 10f) / 4
        stats.forEachIndexed { i, (label, value) ->
            val x = margin + i * (boxW + 10f)
            fillRect(x, y, boxW, 56f, 0xFFF1F4F8.toInt())
            text(x + 10f, y + 28f, 20f, value, brand, bold = true)
            text(x + 10f, y + 46f, 8.5f, label, muted)
        }
        y += 76f
        PinStatus.entries.forEach { s ->
            val n = all.count { it.status == s }
            circle(margin + 5f, y - 3f, 4f, statusColor(s))
            text(margin + 16f, y, 10f, "${s.label()}: $n", ink)
            y += 16f
        }

        y += 16f
        text(margin, y, 12f, "Planos", ink, bold = true)
        y += 8f
        line(margin, y, width - margin, y, rule)
        y += 14f
        for (doc in data.documents) {
            if (y > height - 60f) break
            val pins = data.pins[doc.id].orEmpty()
            val open = pins.count { it.status == PinStatus.OPEN || it.status == PinStatus.IN_PROGRESS }
            text(margin, y, 9.5f, ellipsize(doc.name, 9.5f, 250f), ink, bold = true)
            text(margin + 260f, y, 8.5f, ellipsize(data.folderPath(doc), 8.5f, 140f), muted)
            val right = "${pins.size} obs. · $open pendientes · ${data.measurements[doc.id].orEmpty().size} med."
            text(width - margin - TextMetrics.width(right, 8.5f), y, 8.5f, right, muted)
            y += 15f
        }
        drawFooter(this, footer, 1)
    }

    private suspend fun planBitmap(renderer: PdfDocumentRenderer?, doc: DocumentEntity, page: PageEntity): Bitmap? {
        renderer ?: return null
        val landscape = page.widthPt >= page.heightPt
        val boxW = (if (landscape) pageH else pageW) - 2 * margin
        val maxPx = if (lowRam) 1800 else 2600
        val px = (boxW * 2.5f).roundToInt().coerceAtMost(maxPx)
        return runCatching { renderer.renderPage(doc.firstPage + page.pageIndex, px) }.getOrNull()
    }

    private fun planPage(
        pdf: PdfWriter,
        data: ExportData,
        doc: DocumentEntity,
        page: PageEntity,
        bitmap: Bitmap?,
        pins: List<PinEntity>,
        measures: List<MeasurementEntity>,
        footer: String,
    ) {
        val landscape = page.widthPt >= page.heightPt
        val w = if (landscape) pageH else pageW
        val h = if (landscape) pageW else pageH
        val image = bitmap?.let { pdf.addJpeg(jpeg(it, 82), it.width, it.height) }
        pdf.page(w, h) {
            val title = if (doc.pageCount > 1) "${doc.name} · Hoja ${page.pageIndex + 1}" else doc.name
            text(margin, margin + 6f, 13f, ellipsize(title, 13f, w - 2 * margin, true), ink, bold = true)
            val scale = data.scales[doc.id to page.pageIndex]
            val sub = buildList {
                add(data.folderPath(doc))
                if (doc.revision.isNotBlank()) add("Rev. ${doc.revision}")
                scale?.let { add("Escala " + it.ratioLabel.ifBlank { "1:" + MeasureMath.ratioOf(it.metersPerPoint).roundToInt() }) }
                add("${pins.size} observaciones")
                if (measures.isNotEmpty()) add("${measures.size} mediciones")
            }.joinToString(" · ")
            text(margin, margin + 20f, 8.5f, ellipsize(sub, 8.5f, w - 2 * margin), muted)

            val top = margin + 30f
            val boxW = w - 2 * margin
            val boxH = h - top - 48f
            val aspect = page.widthPt / page.heightPt
            val iw = minOf(boxW, boxH * aspect)
            val ih = iw / aspect
            val ix = margin + (boxW - iw) / 2
            val iy = top + (boxH - ih) / 2
            if (image != null) image(image, ix, iy, iw, ih) else fillRect(ix, iy, iw, ih, 0xFFF4F4F4.toInt())
            strokeRect(ix, iy, iw, ih, rule)

            measures.forEach { m -> drawMeasurement(this, m, ix, iy, iw, ih) }
            pins.forEach { pin -> marker(this, pin, ix + pin.x * iw, iy + pin.y * ih) }

            // Leyenda de estados
            var lx = margin
            val ly = h - 34f
            PinStatus.entries.forEach { s ->
                circle(lx + 4f, ly - 3f, 3.5f, statusColor(s))
                text(lx + 11f, ly, 7.5f, s.label(), muted)
                lx += 16f + TextMetrics.width(s.label(), 7.5f)
            }
            drawFooter(this, footer, pdf.pageCount + 1)
        }
    }

    private fun marker(p: PdfWriter.Page, pin: PinEntity, x: Float, y: Float, r: Float = 7f) {
        p.circle(x, y, r, statusColor(pin.status), stroke = 0xFFFFFFFF.toInt(), lineWidth = 1.2f)
        val size = if (pin.number > 99) r * 0.85f else r * 1.05f
        p.textCentered(x, y + size * 0.36f, size, pin.number.toString(), 0xFFFFFFFF.toInt(), bold = true)
    }

    private fun drawMeasurement(p: PdfWriter.Page, m: MeasurementEntity, ix: Float, iy: Float, iw: Float, ih: Float) {
        val pts = MeasureMath.decode(m.points).map { (ix + it.x * iw) to (iy + it.y * ih) }
        if (pts.isEmpty()) return
        val closed = m.type == MeasurementType.AREA
        p.path(pts, measureColor, 1.1f, closed, fillAlpha = closed)
        val anchor = when (m.type) {
            MeasurementType.AREA -> pts.map { it.first }.average().toFloat() to pts.map { it.second }.average().toFloat()
            MeasurementType.DISTANCE -> ((pts.first().first + pts.last().first) / 2) to ((pts.first().second + pts.last().second) / 2)
            MeasurementType.POLYLINE -> pts.last()
        }
        val label = if (m.label.isBlank()) display(m) else "${m.label}: ${display(m)}"
        val tw = TextMetrics.width(label, 6.5f, true)
        p.fillRect(anchor.first - tw / 2 - 3f, anchor.second - 6f, tw + 6f, 10f, measureColor)
        p.text(anchor.first - tw / 2, anchor.second + 1.5f, 6.5f, label, 0xFFFFFFFF.toInt(), bold = true)
    }

    private fun display(m: MeasurementEntity) =
        if (m.type == MeasurementType.AREA) MeasureMath.formatArea(m.value) else MeasureMath.formatLength(m.value)

    /** Páginas verticales que se llenan de arriba abajo y saltan cuando no cabe un bloque. */
    private inner class Flow(val pdf: PdfWriter, val footer: String) {
        var page: PdfWriter.Page? = null
        var y = 0f
        val bottom get() = pageH - 40f

        fun ensure(h: Float): PdfWriter.Page {
            val p = page
            if (p == null || y + h > bottom) {
                finish()
                return pdf.startPage(pageW, pageH).also { page = it; y = margin }
            }
            return p
        }

        fun finish() {
            page?.let { drawFooter(it, footer, pdf.pageCount + 1); pdf.finishPage(it) }
            page = null
        }
    }

    private fun pinBlock(flow: Flow, data: ExportData, doc: DocumentEntity, page: PageEntity, pin: PinEntity, plan: Bitmap?) {
        val contentW = pageW - 2 * margin
        // Encabezado + ubicación + texto
        val title = pin.title.ifBlank { "Observación ${pin.number}" }
        val meta = buildList {
            add(if (doc.pageCount > 1) "${doc.name} · Hoja ${page.pageIndex + 1}" else doc.name)
            add("Prioridad ${pin.priority.label().lowercase()}")
            if (pin.assignee.isNotBlank()) add("Responsable: ${pin.assignee}")
            pin.dueDate?.let { add("Vence: ${Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate().format(DATE)}") }
            add("Creado: ${Instant.ofEpochMilli(pin.createdAt).atZone(ZoneId.systemDefault()).toLocalDate().format(DATE)}")
        }.joinToString(" · ")
        val fieldLines = data.fields.mapNotNull { f ->
            val v = data.values[pin.id]?.get(f.id)?.let { fieldValue(f, it) }
            if (v.isNullOrBlank()) null else "${f.name}: $v"
        }
        val locW = 200f
        val locH = 134f
        val textW = if (plan != null) contentW - locW - 14f else contentW
        val noteLines = if (pin.note.isBlank()) emptyList() else TextMetrics.wrap(pin.note, 9.5f, textW).take(45)
        val fieldWrapped = fieldLines.flatMap { TextMetrics.wrap(it, 9f, textW) }
        val metaLines = TextMetrics.wrap(meta, 8f, contentW)
        val textH = noteLines.size * 12.5f + (if (fieldWrapped.isEmpty()) 0f else 6f + fieldWrapped.size * 11.5f)
        val bodyH = maxOf(if (plan != null) locH else 0f, textH)
        val headH = 22f + metaLines.size * 10.5f + 6f

        var p = flow.ensure(headH + bodyH + 14f)
        var y = flow.y
        marker(p, pin, margin + 9f, y + 8f, 9f)
        val status = pin.status.label()
        val sw = TextMetrics.width(status, 8f, true) + 12f
        p.fillRect(pageW - margin - sw, y + 1f, sw, 14f, statusColor(pin.status))
        p.text(pageW - margin - sw + 6f, y + 11f, 8f, status, 0xFFFFFFFF.toInt(), bold = true)
        p.text(margin + 24f, y + 12f, 12f, ellipsize(title, 12f, contentW - 30f - sw, true), ink, bold = true)
        y += 22f
        metaLines.forEach { p.text(margin, y + 7f, 8f, it, muted); y += 10.5f }
        y += 6f

        if (plan != null) {
            val crop = locationCrop(plan, pin)
            if (crop != null) {
                val (bytes, cw, ch, pos) = crop
                val img = flow.pdf.addJpeg(bytes, cw, ch)
                p.image(img, margin, y, locW, locH)
                p.strokeRect(margin, y, locW, locH, rule)
                marker(p, pin, margin + pos.first * locW, y + pos.second * locH)
            }
        }
        val tx = if (plan != null) margin + locW + 14f else margin
        var ty = y + 9f
        noteLines.forEach { p.text(tx, ty, 9.5f, it, ink); ty += 12.5f }
        if (fieldWrapped.isNotEmpty()) {
            ty += 6f
            fieldWrapped.forEach { p.text(tx, ty, 9f, it, muted); ty += 11.5f }
        }
        y += bodyH + 10f
        flow.y = y

        // Fotos en dos columnas
        val photos = data.photos[pin.id].orEmpty()
        val colW = (contentW - 12f) / 2
        var col = 0
        var rowH = 0f
        for (photo in photos) {
            val loaded = photoJpeg(photo) ?: continue
            val (bytes, pw, ph) = loaded
            var dw = colW
            var dh = colW * ph / pw
            if (dh > 210f) { dh = 210f; dw = dh * pw / ph }
            val caption = if (photo.caption.isBlank()) emptyList() else TextMetrics.wrap(photo.caption, 8f, colW).take(2)
            val cellH = dh + 4f + caption.size * 10f + 10f
            if (col == 0) {
                p = flow.ensure(cellH)
                rowH = 0f
            }
            val img = flow.pdf.addJpeg(bytes, pw, ph)
            val x = margin + col * (colW + 12f)
            p.image(img, x + (colW - dw) / 2, flow.y, dw, dh)
            var cy = flow.y + dh + 11f
            caption.forEach { p.text(x, cy, 8f, it, muted); cy += 10f }
            rowH = maxOf(rowH, cellH)
            col++
            if (col == 2) { col = 0; flow.y += rowH }
        }
        if (col == 1) flow.y += rowH
        val pp = flow.ensure(10f)
        pp.line(margin, flow.y + 2f, pageW - margin, flow.y + 2f, rule)
        flow.y += 14f
    }

    private data class Crop(val bytes: ByteArray, val w: Int, val h: Int, val pos: Pair<Float, Float>)

    /** Recorte del plano alrededor del pin, con la posición relativa del pin dentro del recorte. */
    private fun locationCrop(plan: Bitmap, pin: PinEntity): Crop? = runCatching {
        val cw = minOf(plan.width, 480)
        val ch = minOf(plan.height, (cw * 0.67f).roundToInt())
        val px = (pin.x * plan.width).roundToInt()
        val py = (pin.y * plan.height).roundToInt()
        val x = (px - cw / 2).coerceIn(0, plan.width - cw)
        val y = (py - ch / 2).coerceIn(0, plan.height - ch)
        val sub = Bitmap.createBitmap(plan, x, y, cw, ch)
        val bytes = jpeg(sub, 85)
        if (sub !== plan) sub.recycle()
        Crop(bytes, cw, ch, (px - x).toFloat() / cw to (py - y).toFloat() / ch)
    }.getOrNull()

    /** Foto reducida a ~1280 px como JPEG; se decodifica con submuestreo para no gastar memoria. */
    private fun photoJpeg(photo: PhotoEntity): Triple<ByteArray, Int, Int>? = runCatching {
        val file = File(photo.filePath).takeIf { it.exists() } ?: File(photo.thumbnailPath)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        val maxSide = if (lowRam) 1024 else 1400
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        val bmp = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        try {
            Triple(jpeg(bmp, 80), bmp.width, bmp.height)
        } finally {
            bmp.recycle()
        }
    }.getOrNull()

    private fun measurementTable(flow: Flow, data: ExportData) {
        val rows = data.documents.flatMap { d -> data.measurements[d.id].orEmpty().map { d to it } }
        if (rows.isEmpty()) return
        flow.finish()
        var p = flow.ensure(40f)
        p.text(margin, flow.y + 14f, 14f, "Mediciones", ink, bold = true)
        flow.y += 26f
        val cols = listOf(margin, margin + 190f, margin + 240f, margin + 300f, pageW - margin)
        fun header(page: PdfWriter.Page) {
            page.fillRect(margin, flow.y, pageW - 2 * margin, 16f, brand)
            listOf("Plano", "Hoja", "Tipo", "Etiqueta").forEachIndexed { i, s -> page.text(cols[i] + 4f, flow.y + 11f, 8f, s, 0xFFFFFFFF.toInt(), bold = true) }
            page.text(pageW - margin - 4f - TextMetrics.width("Valor", 8f, true), flow.y + 11f, 8f, "Valor", 0xFFFFFFFF.toInt(), bold = true)
            flow.y += 16f
        }
        header(p)
        rows.forEachIndexed { i, (doc, m) ->
            val before = flow.page
            p = flow.ensure(14f)
            if (p !== before) header(p)
            if (i % 2 == 1) p.fillRect(margin, flow.y, pageW - 2 * margin, 14f, 0xFFF4F6F9.toInt())
            p.text(cols[0] + 4f, flow.y + 10f, 8f, ellipsize(doc.name, 8f, 182f), ink)
            p.text(cols[1] + 4f, flow.y + 10f, 8f, "${m.pageIndex + 1}", ink)
            p.text(cols[2] + 4f, flow.y + 10f, 8f, typeLabel(m.type), ink)
            p.text(cols[3] + 4f, flow.y + 10f, 8f, ellipsize(m.label, 8f, 140f), ink)
            val v = display(m)
            p.text(pageW - margin - 4f - TextMetrics.width(v, 8f, true), flow.y + 10f, 8f, v, ink, bold = true)
            flow.y += 14f
        }
    }

    // ---------------------------------------------------------------- Excel

    private fun writeExcel(data: ExportData, file: File) {
        val fields = data.fields
        val obsRows = mutableListOf<List<Cell>>()
        val photoRows = mutableListOf<List<Cell>>()
        val measureRows = mutableListOf<List<Cell>>()
        val planRows = mutableListOf<List<Cell>>()
        data.documents.forEach { doc ->
            val folder = data.folderPath(doc)
            val pins = data.pins[doc.id].orEmpty().sortedBy { it.number }
            pins.forEach { pin ->
                val photos = data.photos[pin.id].orEmpty()
                obsRows += listOf(
                    cell(doc.name), cell(folder), cell(pin.pageIndex + 1), cell(pin.number),
                    cell(pin.title), cell(pin.status.label()), cell(pin.priority.label()), cell(pin.assignee),
                    cell(pin.dueDate?.let { dateOf(it) }), cell(pin.note), cell(photos.size),
                ) + fields.map { f ->
                    val raw = data.values[pin.id]?.get(f.id)
                    val number = if (f.type == FieldType.NUMBER) raw?.replace(',', '.')?.toDoubleOrNull() else null
                    if (number != null) cell(number) else cell(raw?.let { fieldValue(f, it) })
                } + listOf(
                    cell(dateTimeOf(pin.createdAt)), cell(dateTimeOf(pin.updatedAt)),
                    cell((pin.x * 100.0)), cell((pin.y * 100.0)),
                )
                photos.forEachIndexed { k, photo ->
                    photoRows += listOf(
                        cell(doc.name), cell(pin.number), cell(pin.title), cell(photoZipName(doc, pin, k)),
                        cell(photo.caption), cell(dateTimeOf(photo.takenAt)),
                    )
                }
            }
            data.measurements[doc.id].orEmpty().forEach { m ->
                val scale = data.scales[doc.id to m.pageIndex]
                measureRows += listOf(
                    cell(doc.name), cell(folder), cell(m.pageIndex + 1), cell(typeLabel(m.type)), cell(m.label),
                    cell(m.value), cell(if (m.type == MeasurementType.AREA) "m²" else "m"),
                    cell(scale?.let { it.ratioLabel.ifBlank { "1:" + MeasureMath.ratioOf(it.metersPerPoint).roundToInt() } }),
                    cell(MeasureMath.decode(m.points).size),
                )
            }
            planRows += listOf(
                cell(doc.name), cell(folder), cell(doc.pageCount), cell(doc.revision), cell(dateOf(doc.importedAt)),
                cell(pins.size), cell(pins.count { it.status == PinStatus.OPEN || it.status == PinStatus.IN_PROGRESS }),
                cell(data.measurements[doc.id].orEmpty().size),
            )
        }
        val sheets = listOf(
            Sheet(
                "Observaciones",
                listOf("Plano", "Carpeta", "Hoja", "N°", "Título", "Estado", "Prioridad", "Responsable", "Fecha límite", "Nota", "Fotos") +
                    fields.map { it.name } + listOf("Creado", "Actualizado", "X (%)", "Y (%)"),
                listOf(28, 26, 7, 6, 32, 12, 11, 18, 13, 50, 7) + fields.map { 18 } + listOf(17, 17, 9, 9),
                obsRows,
            ),
            Sheet("Mediciones", listOf("Plano", "Carpeta", "Hoja", "Tipo", "Etiqueta", "Valor", "Unidad", "Escala", "Puntos"), listOf(28, 26, 7, 12, 28, 12, 8, 10, 8), measureRows),
            Sheet("Fotos", listOf("Plano", "N°", "Observación", "Archivo en el ZIP", "Leyenda", "Fecha"), listOf(28, 6, 32, 44, 36, 17), photoRows),
            Sheet("Planos", listOf("Plano", "Carpeta", "Hojas", "Revisión", "Importado", "Observaciones", "Pendientes", "Mediciones"), listOf(30, 30, 8, 10, 12, 14, 12, 12), planRows),
        )
        file.outputStream().buffered().use { XlsxWriter.write(sheets, it) }
    }

    // ---------------------------------------------------------------- utilidades

    private fun fieldValue(f: CustomFieldEntity, raw: String): String = when (f.type) {
        FieldType.BOOLEAN -> if (raw == "true") "Sí" else "No"
        FieldType.DATE -> runCatching { LocalDate.parse(raw).format(DATE) }.getOrDefault(raw)
        else -> raw
    }

    private fun typeLabel(t: MeasurementType) = when (t) {
        MeasurementType.DISTANCE -> "Distancia"
        MeasurementType.POLYLINE -> "Polilínea"
        MeasurementType.AREA -> "Área"
    }

    private fun jpeg(bitmap: Bitmap, quality: Int): ByteArray =
        ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, quality, it) }.toByteArray()

    private fun ellipsize(s: String, size: Float, max: Float, bold: Boolean = false): String {
        if (TextMetrics.width(s, size, bold) <= max) return s
        var end = s.length
        while (end > 1 && TextMetrics.width(s.substring(0, end) + "…", size, bold) > max) end--
        return s.substring(0, end) + "…"
    }

    private fun dateOf(millis: Long) = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate().format(DATE)
    private fun dateTimeOf(millis: Long) = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(DATE_TIME)

    companion object {
        private val DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy")
        private val DATE_TIME = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")

        fun safeName(s: String) = s.replace(Regex("""[\\/:*?"<>|\s]+"""), "_").trim('_').take(60).ifBlank { "proyecto" }

        fun photoZipName(doc: DocumentEntity, pin: PinEntity, index: Int) =
            "fotos/${safeName(doc.name)}/obs-${pin.number.toString().padStart(3, '0')}-${index + 1}.jpg"
    }
}
