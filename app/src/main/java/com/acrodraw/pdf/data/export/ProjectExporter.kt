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
import com.acrodraw.pdf.data.db.rfiCode
import com.acrodraw.pdf.data.db.AnnotationEntity
import com.acrodraw.pdf.data.db.PinEventEntity
import com.acrodraw.pdf.data.db.PersonEntity
import com.acrodraw.pdf.data.db.AttachmentEntity
import com.acrodraw.pdf.data.db.PinEventType
import com.acrodraw.pdf.data.annot.AnnotPainter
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
import java.util.Base64
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

enum class ExportKind(val label: String) { PDF("Informe PDF"), RFI("Informe de RFI"), HTML("Informe HTML"), EXCEL("Excel"), ZIP("Paquete ZIP") }

private val PinEntity.isPending get() = status == PinStatus.OPEN || status == PinStatus.IN_PROGRESS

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
    val events: Map<String, List<PinEventEntity>> = emptyMap(),
    val annotations: Map<String, List<AnnotationEntity>> = emptyMap(),
    val people: List<PersonEntity> = emptyList(),
    /** Adjuntos de subsanaciones y comentarios, por evento. */
    val attachments: Map<String, List<AttachmentEntity>> = emptyMap(),
) {
    /** Si no es null, el informe es parcial (para un responsable o una especialidad): pie de página y portada. */
    var footerLabel: String? = null
        private set
    var kickerLabel: String? = null
        private set

    /** Informe parcial: solo planos con pines. */
    val partial get() = rfiOnly || footerLabel != null

    /** Copia con solo los pines que cumplen [keep] y sin mediciones; las anotaciones solo en esas hojas. */
    private fun subset(footer: String, kicker: String, keep: (docId: String, pin: PinEntity) -> Boolean): ExportData {
        val kept = pins.mapValues { (docId, v) -> v.filter { keep(docId, it) } }.filterValues { it.isNotEmpty() }
        val keepAnnotations = annotations.mapValues { (docId, v) ->
            val pagesWith = kept[docId].orEmpty().map { it.pageIndex }.toSet()
            v.filter { it.pageIndex in pagesWith }
        }.filterValues { it.isNotEmpty() }
        return ExportData(project, folders, documents, pages, kept, photos, fields, values, scales, emptyMap(), events, keepAnnotations, people, attachments)
            .also { it.footerLabel = footer; it.kickerLabel = kicker }
    }

    /** Pendientes de un responsable, o un solo pin si se da [pinId]. */
    fun forAssignee(name: String, pinId: String?): ExportData {
        val who = name.trim().ifBlank { "Responsable" }
        return subset("Pendientes de $who", "PENDIENTES ASIGNADOS A ${who.uppercase()}") { _, p ->
            if (pinId != null) p.id == pinId
            else p.assignee.trim().equals(name.trim(), ignoreCase = true) && p.isPending
        }
    }

    /** true si la carpeta [folderId] es [rootId] o está dentro de ella. */
    fun inFolder(folderId: String?, rootId: String): Boolean {
        var id = folderId
        var guard = 0
        while (id != null && guard++ < 50) {
            if (id == rootId) return true
            id = folders[id]?.parentId
        }
        return false
    }

    /**
     * Observaciones y/o RFI de una especialidad: los pines de los planos de esa carpeta (y subcarpetas)
     * y los asignados a responsables de esa especialidad.
     */
    fun forSpecialty(specialtyId: String, observations: Boolean, rfis: Boolean, pendingOnly: Boolean): ExportData {
        val name = folders[specialtyId]?.name ?: "Especialidad"
        val docFolder = documents.associate { it.id to it.specialtyId }
        val team = people.filter { inFolder(it.specialtyId, specialtyId) }.map { it.name.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
        val what = when {
            observations && !rfis -> "Observaciones"
            rfis && !observations -> "RFI"
            else -> "Observaciones y RFI"
        }
        val prefix = if (pendingOnly) "$what pendientes" else what
        return subset("$prefix · $name", "${prefix.uppercase()} · ${name.uppercase()}") { docId, p ->
            (if (p.isRfi) rfis else observations) &&
                (!pendingOnly || p.isPending) &&
                (inFolder(docFolder[docId], specialtyId) || p.assignee.trim().lowercase() in team)
        }
    }

    /** Páginas del plano que salen en el informe: con pines, mediciones o anotaciones. */
    fun pageIndices(doc: DocumentEntity): List<Int> =
        (pins[doc.id].orEmpty().map { it.pageIndex } + measurements[doc.id].orEmpty().map { it.pageIndex } +
            annotations[doc.id].orEmpty().map { it.pageIndex }).distinct().sorted()

    fun hasContent(doc: DocumentEntity) = pageIndices(doc).isNotEmpty()

    fun annotationsOn(docId: String, pageIndex: Int) = annotations[docId].orEmpty().filter { it.pageIndex == pageIndex }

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

    /** true si es el informe solo de RFI. */
    var rfiOnly = false
        private set

    val rfis: List<Pair<DocumentEntity, PinEntity>>
        get() = documents.flatMap { d -> pins[d.id].orEmpty().filter { it.isRfi }.map { d to it } }.sortedBy { it.second.rfiNumber ?: Int.MAX_VALUE }

    /** Copia con solo los RFI y sin mediciones, para el informe de RFI. */
    fun onlyRfi(): ExportData {
        val rfiPins = pins.mapValues { (_, v) -> v.filter { it.isRfi } }.filterValues { it.isNotEmpty() }
        // Las anotaciones van solo en las hojas que tienen algún RFI.
        val rfiAnnotations = annotations.mapValues { (docId, v) ->
            val pagesWithRfi = rfiPins[docId].orEmpty().map { it.pageIndex }.toSet()
            v.filter { it.pageIndex in pagesWithRfi }
        }.filterValues { it.isNotEmpty() }
        return ExportData(project, folders, documents, pages, rfiPins, photos, fields, values, scales, emptyMap(), events, rfiAnnotations, people, attachments)
            .also { it.rfiOnly = true }
    }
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
            ExportKind.RFI -> File(dir, "${base}_RFI.pdf").also { writePdf(data.onlyRfi(), it, progress) }
            ExportKind.HTML -> File(dir, "$base.html").also { file ->
                withAssets(data, dir, planImages = true, progress) { assets -> writeHtml(data, assets, file, progress) }
            }
            ExportKind.EXCEL -> File(dir, "$base.xlsx").also { file ->
                withAssets(data, dir, planImages = false, progress) { assets -> progress("Armando Excel…"); writeExcel(data, assets, file) }
            }
            ExportKind.ZIP -> File(dir, "$base.zip").also { zipFile ->
                val pdf = File(dir, "informe.pdf").also { writePdf(data, it, progress) }
                val html = File(dir, "informe.html")
                val xlsx = File(dir, "observaciones.xlsx")
                withAssets(data, dir, planImages = true, progress) { assets ->
                    writeHtml(data, assets, html, progress)
                    progress("Armando Excel…")
                    writeExcel(data, assets, xlsx)
                }
                ZipOutputStream(zipFile.outputStream().buffered()).use { zip ->
                    fun copy(name: String, file: File) {
                        if (!file.exists()) return
                        zip.putNextEntry(ZipEntry(name))
                        file.inputStream().use { it.copyTo(zip) }
                        zip.closeEntry()
                    }
                    copy("$base/informe.pdf", pdf)
                    copy("$base/informe.html", html)
                    copy("$base/observaciones.xlsx", xlsx)
                    var n = 0
                    val total = data.photos.values.sumOf { it.size }
                    data.documents.forEach { doc ->
                        data.pins[doc.id].orEmpty().forEach { pin ->
                            data.photos[pin.id].orEmpty().forEachIndexed { k, photo ->
                                progress("Copiando fotos ${++n} de $total…")
                                copy("$base/${photoZipName(doc, pin, k)}", File(photo.filePath))
                            }
                            // Fotos y archivos de las subsanaciones.
                            val used = mutableSetOf<String>()
                            data.events[pin.id].orEmpty().forEach { e ->
                                data.attachments[e.id].orEmpty().forEach { a ->
                                    var name = safeFileName(a.name.ifBlank { File(a.filePath).name })
                                    if (!used.add(name)) name = "${a.id.take(6)}_$name".also { used.add(it) }
                                    copy("$base/adjuntos/${safeName(doc.name)}/obs-${pin.number.toString().padStart(3, '0')}/$name", File(a.filePath))
                                }
                            }
                        }
                    }
                }
                pdf.delete()
                html.delete()
                xlsx.delete()
            }
        }
    }

    /**
     * PDF con lo que le toca a un responsable (o un solo pin) para mandarlo por correo.
     * Devuelve el archivo, el asunto y el texto del correo.
     */
    suspend fun exportForAssignee(projectId: String, name: String, pinId: String? = null, progress: (String) -> Unit): Triple<File, String, String> =
        withContext(Dispatchers.IO) {
            val data = load(projectId).forAssignee(name, pinId)
            val dir = File(context.cacheDir, "exports").apply { deleteRecursively(); mkdirs() }
            val list = data.documents.flatMap { d -> data.pins[d.id].orEmpty().sortedBy { it.number }.map { d to it } }
            val who = name.trim().ifBlank { "responsable" }
            val file = File(dir, "${safeName(data.project.name)}_${safeName(who)}_${LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE)}.pdf")
            writePdf(data, file, progress)
            val subject = if (pinId != null && list.size == 1) {
                "${data.project.name} · ${pinTitle(list[0].second)}"
            } else {
                "${data.project.name} · Pendientes (${list.size})"
            }
            val body = buildString {
                append("Hola ${who},\n\n")
                if (list.isEmpty()) append("No tienes observaciones pendientes en el proyecto ${data.project.name}.\n")
                else {
                    append(
                        if (pinId != null) "Te envío esta observación del proyecto ${data.project.name}:\n\n"
                        else "Te envío las observaciones y consultas pendientes del proyecto ${data.project.name} que te corresponden (${list.size}):\n\n",
                    )
                    list.forEach { (doc, pin) ->
                        append("• ${pinTitle(pin)} — ${doc.name}")
                        pin.dueDate?.let { append(" — vence ${dateOf(it)}") }
                        append("\n")
                    }
                    append("\nEl detalle con la ubicación en el plano y las fotos va en el PDF adjunto.\n")
                }
                append("\nEnviado con AcroDrawPDF")
            }
            Triple(file, subject, body)
        }

    /**
     * PDF de una especialidad para mandarlo por correo a su equipo.
     * Devuelve el archivo, el asunto y el texto del correo.
     */
    suspend fun exportForSpecialty(
        projectId: String,
        specialtyId: String,
        observations: Boolean,
        rfis: Boolean,
        pendingOnly: Boolean,
        progress: (String) -> Unit,
    ): Triple<File, String, String> = withContext(Dispatchers.IO) {
        val data = load(projectId).forSpecialty(specialtyId, observations, rfis, pendingOnly)
        val name = data.folders[specialtyId]?.name ?: "Especialidad"
        val dir = File(context.cacheDir, "exports").apply { deleteRecursively(); mkdirs() }
        val list = data.documents.flatMap { d -> data.pins[d.id].orEmpty().sortedBy { it.number }.map { d to it } }
        val file = File(dir, "${safeName(data.project.name)}_${safeName(name)}_${LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE)}.pdf")
        writePdf(data, file, progress)
        val label = data.footerLabel ?: name
        val subject = "${data.project.name} · $label (${list.size})"
        val body = buildString {
            append("Hola,\n\n")
            if (list.isEmpty()) append("No hay registros para $name en el proyecto ${data.project.name} con el filtro elegido.\n")
            else {
                append("Les envío ${label.lowercase()} del proyecto ${data.project.name} (${list.size}):\n\n")
                list.forEach { (doc, pin) ->
                    append("• ${pinTitle(pin)} — ${doc.name}")
                    if (pin.assignee.isNotBlank()) append(" — ${pin.assignee.trim()}")
                    if (pin.isPending) pin.dueDate?.let { append(" — vence ${dateOf(it)}") }
                    append("\n")
                }
                append("\nEl detalle con la ubicación en el plano y las fotos va en el PDF adjunto.\n")
            }
            append("\nEnviado con AcroDrawPDF")
        }
        Triple(file, subject, body)
    }

    /** Imágenes intermedias en disco: plano de cada página y recorte de cada pin con su marca. */
    private class Assets(val plans: Map<Pair<String, Int>, File>, val crops: Map<String, File>)

    private suspend fun <T> withAssets(data: ExportData, dir: File, planImages: Boolean, progress: (String) -> Unit, block: suspend (Assets) -> T): T {
        val tmp = File(dir, "tmp").apply { mkdirs() }
        try {
            val plans = mutableMapOf<Pair<String, Int>, File>()
            val crops = mutableMapOf<String, File>()
            val docs = data.documents.filter { data.hasContent(it) }
            docs.forEachIndexed { i, doc ->
                progress("Preparando plano ${i + 1} de ${docs.size}: ${doc.name}")
                val pins = data.pins[doc.id].orEmpty()
                val indices = data.pageIndices(doc)
                val renderer = runCatching { PdfDocumentRenderer(File(doc.filePath)) }.getOrNull() ?: return@forEachIndexed
                try {
                    for (pageIndex in indices) {
                        val page = data.pages[doc.id to pageIndex] ?: continue
                        val px = if (planImages) (if (lowRam) 1800 else 2400) else 1400
                        val plan = runCatching { renderer.renderPage(doc.firstPage + page.pageIndex, px) }.getOrNull() ?: continue
                        annotate(plan, data, doc.id, pageIndex)
                        try {
                            if (planImages) {
                                plans[doc.id to pageIndex] = File(tmp, "plano_${plans.size}.jpg").also { it.writeBytes(jpeg(plan, 80)) }
                            }
                            for (pin in pins.filter { it.pageIndex == pageIndex }) {
                                markedCrop(plan, pin)?.let { bytes -> crops[pin.id] = File(tmp, "ubic_${pin.id}.jpg").also { it.writeBytes(bytes) } }
                            }
                        } finally {
                            plan.recycle()
                        }
                    }
                } finally {
                    renderer.close()
                }
            }
            return block(Assets(plans, crops))
        } finally {
            tmp.deleteRecursively()
        }
    }

    /** Recorte alrededor del pin (25 % del ancho del plano) con la marca numerada dibujada. */
    private fun markedCrop(plan: Bitmap, pin: PinEntity): ByteArray? = runCatching {
        val cw = (plan.width * 0.28f).roundToInt().coerceIn(120, plan.width)
        val ch = (cw * 0.67f).roundToInt().coerceAtMost(plan.height)
        val px = (pin.x * plan.width).roundToInt()
        val py = (pin.y * plan.height).roundToInt()
        val x = (px - cw / 2).coerceIn(0, plan.width - cw)
        val y = (py - ch / 2).coerceIn(0, plan.height - ch)
        val out = Bitmap.createBitmap(cw, ch, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(out)
        canvas.drawBitmap(plan, -x.toFloat(), -y.toFloat(), null)
        val r = cw * 0.045f
        val cx = (px - x).toFloat()
        val cy = (py - y).toFloat()
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        paint.color = android.graphics.Color.WHITE
        if (pin.isRfi) canvas.drawRect(cx - r * 1.18f, cy - r * 1.18f, cx + r * 1.18f, cy + r * 1.18f, paint)
        else canvas.drawCircle(cx, cy, r * 1.18f, paint)
        paint.color = statusColor(pin.status)
        if (pin.isRfi) canvas.drawRect(cx - r, cy - r, cx + r, cy + r, paint)
        else canvas.drawCircle(cx, cy, r, paint)
        paint.color = android.graphics.Color.WHITE
        paint.textAlign = android.graphics.Paint.Align.CENTER
        paint.typeface = android.graphics.Typeface.DEFAULT_BOLD
        val n = shownNumber(pin)
        paint.textSize = r * (if (n > 99) 0.85f else 1.1f)
        canvas.drawText(n.toString(), cx, cy + paint.textSize * 0.36f, paint)
        try { jpeg(out, 85) } finally { out.recycle() }
    }.getOrNull()

    /** Dibuja las anotaciones de la página sobre la imagen del plano (sale así en recortes, PDF y HTML). */
    private fun annotate(plan: Bitmap, data: ExportData, docId: String, pageIndex: Int) {
        val list = data.annotationsOn(docId, pageIndex)
        if (list.isEmpty() || !plan.isMutable) return
        runCatching { AnnotPainter.draw(android.graphics.Canvas(plan), plan.width.toFloat(), plan.height.toFloat(), list) }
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
            events = dao.events(projectId).groupBy { it.pinId },
            annotations = dao.annotations(projectId).groupBy { it.documentId },
            people = dao.people(projectId),
            attachments = dao.attachments(projectId).groupBy { it.eventId },
        )
    }

    // ---------------------------------------------------------------- PDF

    private suspend fun writePdf(data: ExportData, file: File, progress: (String) -> Unit) {
        file.outputStream().buffered(64 * 1024).use { os ->
            val pdf = PdfWriter(os)
            val footer = data.project.name + when {
                data.footerLabel != null -> " · ${data.footerLabel}"
                data.rfiOnly -> " · Registro de RFI"
                else -> " · Informe de observaciones"
            }
            val flow = Flow(pdf, footer)
            cover(pdf, data, footer)
            val withContent = data.documents.filter { data.hasContent(it) }
            withContent.forEachIndexed { i, doc ->
                progress("Plano ${i + 1} de ${withContent.size}: ${doc.name}")
                val pins = data.pins[doc.id].orEmpty()
                val measures = data.measurements[doc.id].orEmpty()
                val pageIndices = data.pageIndices(doc)
                val renderer = runCatching { PdfDocumentRenderer(File(doc.filePath)) }.getOrNull()
                try {
                    for (pageIndex in pageIndices) {
                        val page = data.pages[doc.id to pageIndex] ?: continue
                        val pagePins = pins.filter { it.pageIndex == pageIndex }.sortedWith(compareBy({ it.isRfi }, { if (it.isRfi) it.rfiNumber ?: 0 else it.number }))
                        val pageMeasures = measures.filter { it.pageIndex == pageIndex }
                        flow.finish()
                        val bitmap = planBitmap(renderer, doc, page)?.also { annotate(it, data, doc.id, pageIndex) }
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
            rfiTable(flow, data)
            flow.finish()
            if (pdf.pageCount == 0) cover(pdf, data, footer)
            pdf.close((if (data.rfiOnly) "Registro de RFI · " else "Informe · ") + data.project.name)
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
        p.text(margin, p.height - 14f, 7.5f, footer, muted)
        val label = "Página $number"
        p.text(p.width - margin - TextMetrics.width(label, 7.5f), p.height - 14f, 7.5f, label, muted)
    }

    private fun cover(pdf: PdfWriter, data: ExportData, footer: String) = pdf.page(pageW, pageH) {
        fillRect(0f, 0f, width, 210f, brand)
        val kicker = when {
            data.kickerLabel != null -> data.kickerLabel!!
            data.rfiOnly -> "REGISTRO DE RFI (SOLICITUDES DE INFORMACIÓN)"
            else -> "INFORME DE OBSERVACIONES"
        }
        text(margin, 80f, 11f, ellipsize(kicker, 11f, width - 2 * margin, true), 0xFFBFD3F0.toInt(), bold = true)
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
        val now = System.currentTimeMillis()
        val stats = if (data.rfiOnly) listOf(
            "RFI" to all.size.toString(),
            "Sin respuesta" to all.count { it.status == PinStatus.OPEN || it.status == PinStatus.IN_PROGRESS }.toString(),
            "Respondidas" to all.count { it.status == PinStatus.RESOLVED }.toString(),
            "Vencidas" to all.count { (it.status == PinStatus.OPEN || it.status == PinStatus.IN_PROGRESS) && (it.dueDate ?: Long.MAX_VALUE) < now }.toString(),
        ) else listOf(
            "Planos" to data.documents.size.toString(),
            "Observaciones" to all.count { !it.isRfi }.toString(),
            "RFI" to all.count { it.isRfi }.toString(),
            "Mediciones" to data.measurementCount.toString(),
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
            text(margin + 16f, y, 10f, "${s.label(data.rfiOnly)}: $n", ink)
            y += 16f
        }

        y += 16f
        text(margin, y, 12f, "Planos", ink, bold = true)
        y += 8f
        line(margin, y, width - margin, y, rule)
        y += 14f
        for (doc in data.documents) {
            if (data.partial && data.pins[doc.id].isNullOrEmpty()) continue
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
            if (pins.any { it.isRfi }) {
                fillRect(lx, ly - 7f, 8f, 8f, muted)
                text(lx + 11f, ly, 7.5f, "Marca cuadrada = RFI", muted)
            }
            drawFooter(this, footer, pdf.pageCount + 1)
        }
    }

    private fun shownNumber(pin: PinEntity) = if (pin.isRfi) pin.rfiNumber ?: pin.number else pin.number

    private fun marker(p: PdfWriter.Page, pin: PinEntity, x: Float, y: Float, r: Float = 7f) {
        if (pin.isRfi) {
            p.fillRect(x - r - 1.2f, y - r - 1.2f, 2 * r + 2.4f, 2 * r + 2.4f, 0xFFFFFFFF.toInt())
            p.fillRect(x - r, y - r, 2 * r, 2 * r, statusColor(pin.status))
        } else {
            p.circle(x, y, r, statusColor(pin.status), stroke = 0xFFFFFFFF.toInt(), lineWidth = 1.2f)
        }
        val n = shownNumber(pin)
        val size = if (n > 99) r * 0.85f else r * 1.05f
        p.textCentered(x, y + size * 0.36f, size, n.toString(), 0xFFFFFFFF.toInt(), bold = true)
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

    /** Texto de la ficha: metadatos, nota y campos adicionales. */
    private fun pinMeta(doc: DocumentEntity, page: PageEntity, pin: PinEntity) = buildList {
        add(if (doc.pageCount > 1) "${doc.name} · Hoja ${page.pageIndex + 1}" else doc.name)
        add("Prioridad ${pin.priority.label().lowercase()}")
        if (pin.assignee.isNotBlank()) add("Responsable: ${pin.assignee}")
        pin.dueDate?.let { add("Vence: ${dateOf(it)}") }
        add("Creado: ${dateOf(pin.createdAt)}")
    }.joinToString(" · ")

    private fun pinFields(data: ExportData, pin: PinEntity) = data.fields.mapNotNull { f ->
        val v = data.values[pin.id]?.get(f.id)?.let { fieldValue(f, it) }
        if (v.isNullOrBlank()) null else f.name to v
    }

    /**
     * Ficha de una observación: encabezado, nota y campos a todo el ancho; debajo, el recorte
     * del plano con el pin a la izquierda y las fotos a la derecha, una debajo de otra.
     */
    private fun pinBlock(flow: Flow, data: ExportData, doc: DocumentEntity, page: PageEntity, pin: PinEntity, plan: Bitmap?) {
        val contentW = pageW - 2 * margin
        val innerX = margin + 10f
        val innerW = contentW - 16f
        val title = pinTitle(pin)
        val ask = askSection(data, doc, page, pin, innerW)
        val historyLines = historyOf(data, pin).flatMap { TextMetrics.wrap(it, 8.5f, contentW - 8f) }.take(30)

        val leftW = 214f
        val gap = 12f
        val rightX = innerX + leftW + gap
        val rightW = innerW - leftW - gap
        val locH = leftW * 0.67f
        // El bloque arranca donde quepan el encabezado, el texto de la observación y al menos el recorte.
        var p = flow.ensure(22f + ask.height + locH + 30f)
        var y = flow.y
        marker(p, pin, margin + 9f, y + 8f, 9f)
        val status = pin.status.label(pin.isRfi)
        val sw = TextMetrics.width(status, 8f, true) + 12f
        p.fillRect(pageW - margin - sw, y + 1f, sw, 14f, statusColor(pin.status))
        p.text(pageW - margin - sw + 6f, y + 11f, 8f, status, 0xFFFFFFFF.toInt(), bold = true)
        p.text(margin + 24f, y + 12f, 12f, ellipsize(title, 12f, contentW - 30f - sw, true), ink, bold = true)
        y += 22f

        // Recuadro rojo: datos, texto, campos, ubicación y fotos de la observación o pregunta.
        var segTop = y
        p.fillRect(margin, y, contentW, ask.height, askTint)
        drawSectionText(p, ask, innerX, y)
        y += ask.height

        val rowTop = y + 4f
        val crop = plan?.let { locationCrop(it, pin) }
        if (crop != null) {
            val img = flow.pdf.addJpeg(crop.bytes, crop.w, crop.h)
            p.image(img, innerX, rowTop, leftW, locH)
            p.strokeRect(innerX, rowTop, leftW, locH, rule)
            marker(p, pin, innerX + crop.pos.first * leftW, rowTop + crop.pos.second * locH)
            p.text(innerX, rowTop + locH + 10f, 7.5f, "Ubicación en el plano", muted)
        }
        val leftBottom = rowTop + (if (crop != null) locH + 16f else 0f)
        val rowPage = p

        // Fotos de la observación a la derecha, una debajo de otra; si no caben, siguen en la página siguiente.
        val photos = data.photos[pin.id].orEmpty()
        var ry = rowTop
        val photoX = if (crop != null) rightX else innerX
        val photoW = if (crop != null) rightW else innerW * 0.62f
        for (photo in photos) {
            val loaded = photoJpeg(photo) ?: continue
            val (bytes, pw, ph) = loaded
            var dw = photoW
            var dh = photoW * ph / pw
            if (dh > 280f) { dh = 280f; dw = dh * pw / ph }
            val caption = if (photo.caption.isBlank()) emptyList() else TextMetrics.wrap(photo.caption, 8f, photoW).take(3)
            val cellH = dh + 4f + caption.size * 10f + 10f
            flow.y = ry
            val before = flow.page
            p = flow.ensure(cellH)
            if (p !== before) {
                // Página nueva: se cierra el recuadro en la anterior y sigue en esta.
                before?.let { closeBox(it, segTop, maxOf(ry, if (before === rowPage) leftBottom else 0f), askColor) }
                ry = flow.y
                segTop = ry
            }
            val img = flow.pdf.addJpeg(bytes, pw, ph)
            p.image(img, photoX + (photoW - dw) / 2, ry, dw, dh)
            var cy = ry + dh + 11f
            caption.forEach { p.text(photoX, cy, 8f, it, muted); cy += 10f }
            ry += cellH
        }
        val askBottom = (if (flow.page === rowPage) maxOf(ry, leftBottom) else ry) + 4f
        closeBox(p, segTop, askBottom, askColor)
        flow.y = askBottom + 8f

        // Recuadro verde: respuesta del RFI o cada subsanación, con sus fotos.
        greenSections(data, pin, innerW).forEach { sec ->
            val photosH = gridHeight(sec.photos.size, innerW)
            val h = sec.height + photosH
            p = flow.ensure(h + 8f)
            y = flow.y
            p.fillRect(margin, y, contentW, h, sec.tint)
            drawSectionText(p, sec, innerX, y)
            drawGrid(flow.pdf, p, sec.photos, innerX, y + sec.height - 2f, innerW)
            closeBox(p, y, y + h, sec.color)
            flow.y = y + h + 8f
        }

        if (historyLines.isNotEmpty()) {
            p = flow.ensure(19f + minOf(historyLines.size, 6) * 10.5f)
            y = flow.y
            p.text(margin, y + 9f, 8f, "HISTORIAL", brand, bold = true); y += 13f
            for (line in historyLines) {
                flow.y = y
                val before = flow.page
                p = flow.ensure(10.5f)
                if (p !== before) y = flow.y
                p.text(margin + 8f, y + 8f, 8.5f, line, muted)
                y += 10.5f
            }
            flow.y = y + 4f
        }
        val pp = flow.ensure(10f)
        pp.line(margin, flow.y + 2f, pageW - margin, flow.y + 2f, rule)
        flow.y += 14f
    }

    private class TLine(val text: String, val size: Float, val color: Int, val bold: Boolean = false) {
        val lead get() = size * 1.32f
    }

    private class Section(
        val label: String,
        val color: Int,
        val tint: Int,
        val lines: List<TLine>,
        val photos: List<AttachmentEntity> = emptyList(),
    ) {
        val height get() = 6f + 12f + lines.sumOf { it.lead.toDouble() }.toFloat() + 6f
    }

    private val askColor = 0xFFC0392B.toInt()
    private val askTint = 0xFFFDF1F0.toInt()
    private val fixColor = 0xFF23824A.toInt()
    private val fixTint = 0xFFEFF8F2.toInt()
    private val waitColor = 0xFF7A808C.toInt()
    private val waitTint = 0xFFF4F5F7.toInt()

    private fun drawSectionText(p: PdfWriter.Page, sec: Section, x: Float, top: Float) {
        var ty = top + 6f
        p.text(x, ty + 8f, 8f, sec.label, sec.color, bold = true)
        ty += 12f
        sec.lines.forEach { l -> p.text(x, ty + l.size * 0.95f, l.size, l.text, l.color, bold = l.bold); ty += l.lead }
    }

    /** Borde fino y barra gruesa a la izquierda: el recuadro de color de la sección. */
    private fun closeBox(p: PdfWriter.Page, top: Float, bottom: Float, color: Int) {
        if (bottom <= top) return
        p.strokeRect(margin, top, pageW - 2 * margin, bottom - top, color, 0.8f)
        p.fillRect(margin, top, 3.5f, bottom - top, color)
    }

    private fun gridHeight(n: Int, width: Float): Float {
        if (n == 0) return 0f
        val cw = (width - 16f) / 3
        return ((n + 2) / 3) * (cw * 0.75f + 8f) + 6f
    }

    /** Fotos en cuadrícula de 3 columnas dentro del recuadro. */
    private fun drawGrid(pdf: PdfWriter, p: PdfWriter.Page, photos: List<AttachmentEntity>, x: Float, top: Float, width: Float) {
        val cw = (width - 16f) / 3
        val ch = cw * 0.75f
        photos.forEachIndexed { i, a ->
            val photo = PhotoEntity(id = a.id, pinId = a.pinId, filePath = a.filePath, thumbnailPath = a.thumbnailPath ?: a.filePath, width = a.width, height = a.height)
            val (bytes, pw, ph) = photoJpeg(photo) ?: return@forEachIndexed
            val cx = x + (i % 3) * (cw + 8f)
            val cy = top + (i / 3) * (ch + 8f)
            var dw = cw
            var dh = cw * ph / pw
            if (dh > ch) { dh = ch; dw = dh * pw / ph }
            p.image(pdf.addJpeg(bytes, pw, ph), cx + (cw - dw) / 2, cy + (ch - dh) / 2, dw, dh)
        }
    }

    /** Recuadro rojo: datos del pin, texto de la observación o pregunta y campos adicionales. */
    private fun askSection(data: ExportData, doc: DocumentEntity, page: PageEntity, pin: PinEntity, width: Float): Section {
        val lines = mutableListOf<TLine>()
        TextMetrics.wrap(pinMeta(doc, page, pin), 8f, width).forEach { lines += TLine(it, 8f, muted) }
        lines += TLine("", 3f, muted)
        TextMetrics.wrap(pin.note.ifBlank { "Sin descripción." }, 9.5f, width).take(40)
            .forEach { lines += TLine(it, 9.5f, if (pin.note.isBlank()) muted else ink) }
        val fields = pinFields(data, pin)
        if (fields.isNotEmpty()) {
            lines += TLine("", 3f, muted)
            fields.forEach { (k, v) -> TextMetrics.wrap("$k: $v", 9f, width).forEach { lines += TLine(it, 9f, muted) } }
        }
        return Section(if (pin.isRfi) "PREGUNTA" else "OBSERVACIÓN", askColor, askTint, lines)
    }

    /** Recuadros verdes: respuesta del RFI o cada subsanación (pendiente en gris si aún no hay). */
    private fun greenSections(data: ExportData, pin: PinEntity, width: Float): List<Section> = buildList {
        if (pin.isRfi) {
            val answered = !pin.answer.isNullOrBlank()
            val lines = TextMetrics.wrap(pin.answer?.takeIf { it.isNotBlank() } ?: "Sin respuesta todavía.", 9.5f, width).take(40)
                .map { TLine(it, 9.5f, if (answered) ink else muted) } +
                listOfNotNull(answerMeta(pin)?.let { TLine(it, 8f, muted) })
            add(Section("RESPUESTA", if (answered) fixColor else waitColor, if (answered) fixTint else waitTint, lines))
        }
        val fixes = data.events[pin.id].orEmpty().filter { it.type == PinEventType.FIX }.takeLast(6)
        if (!pin.isRfi && fixes.isEmpty()) {
            add(Section("SUBSANACIÓN", waitColor, waitTint, listOf(TLine("Pendiente.", 9.5f, muted))))
        }
        fixes.forEach { e ->
            val files = data.attachments[e.id].orEmpty()
            val head = "SUBSANACIÓN · ${dateTimeOf(e.createdAt)}" + if (e.author.isNotBlank()) " · ${e.author}" else ""
            val lines = TextMetrics.wrap(e.text.ifBlank { "—" }, 9.5f, width).take(20).map { TLine(it, 9.5f, ink) } +
                listOfNotNull(
                    e.status?.let { TLine("Quedó: ${it.label(pin.isRfi)}", 8f, muted) },
                    files.filter { !it.isPhoto }.takeIf { it.isNotEmpty() }?.let { f -> TLine("Archivos: " + f.joinToString(", ") { it.name }, 8f, muted) },
                ).flatMap { l -> TextMetrics.wrap(l.text, l.size, width).map { TLine(it, l.size, l.color) } }
            add(Section(head, fixColor, fixTint, lines, files.filter { it.isPhoto }.take(6)))
        }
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

    /** Historial legible de un pin, del más antiguo al más reciente. */
    private fun historyOf(data: ExportData, pin: PinEntity): List<String> {
        val events = data.events[pin.id].orEmpty()
        if (events.isEmpty()) return emptyList()
        return listOf("${dateTimeOf(pin.createdAt)} · Creada") + events.filter { it.type != PinEventType.FIX }.map { e ->
            val head = "${dateTimeOf(e.createdAt)} · " + when (e.type) {
                PinEventType.STATUS -> "Estado: " + (e.status?.label(pin.isRfi) ?: "")
                PinEventType.ASSIGNED -> "Asignada a ${e.text}"
                else -> e.type.label(pin.isRfi) + if (e.author.isNotBlank()) " (${e.author})" else ""
            }
            val body = if (e.type == PinEventType.STATUS || e.type == PinEventType.ASSIGNED) "" else e.text.takeIf { it.isNotBlank() }?.let { ": $it" } ?: ""
            val closed = if (e.type != PinEventType.STATUS) e.status?.let { " → ${it.label(pin.isRfi)}" } ?: "" else ""
            head + body + closed
        }
    }

    private fun pinTitle(pin: PinEntity): String {
        val t = pin.title.ifBlank { if (pin.isRfi) "Consulta" else "Observación ${pin.number}" }
        return pin.rfiCode?.let { "$it · $t" } ?: t
    }

    private fun answerMeta(pin: PinEntity): String? = listOfNotNull(
        pin.answeredBy?.takeIf { it.isNotBlank() }?.let { "Respondido por $it" },
        pin.answeredAt?.let { "el ${dateOf(it)}" },
    ).joinToString(" ").ifBlank { null }

    /** Días que estuvo (o lleva) abierta una consulta. */
    private fun daysOpen(pin: PinEntity): Long {
        val end = pin.answeredAt ?: System.currentTimeMillis()
        return ((end - pin.createdAt) / 86_400_000L).coerceAtLeast(0)
    }

    private fun rfiTable(flow: Flow, data: ExportData) {
        val rows = data.rfis
        if (rows.isEmpty()) return
        flow.finish()
        var p = flow.ensure(40f)
        p.text(margin, flow.y + 14f, 14f, "Registro de RFI", ink, bold = true)
        flow.y += 26f
        val cols = listOf(margin, margin + 52f, margin + 200f, margin + 290f, margin + 345f, margin + 405f)
        val heads = listOf("RFI", "Asunto / pregunta", "Plano", "Responde", "Vence", "Estado")
        fun header(page: PdfWriter.Page) {
            page.fillRect(margin, flow.y, pageW - 2 * margin, 16f, brand)
            heads.forEachIndexed { i, h -> page.text(cols[i] + 4f, flow.y + 11f, 8f, h, 0xFFFFFFFF.toInt(), bold = true) }
            flow.y += 16f
        }
        header(p)
        rows.forEachIndexed { i, (doc, pin) ->
            val subject = TextMetrics.wrap(pin.title.ifBlank { pin.note }.ifBlank { "—" }, 7.5f, 140f).take(3)
            val rowH = maxOf(16f, subject.size * 9.5f + 6f)
            val before = flow.page
            p = flow.ensure(rowH)
            if (p !== before) header(p)
            if (i % 2 == 1) p.fillRect(margin, flow.y, pageW - 2 * margin, rowH, 0xFFF4F6F9.toInt())
            val by = flow.y + 10.5f
            p.text(cols[0] + 4f, by, 8f, pin.rfiCode ?: "", ink, bold = true)
            subject.forEachIndexed { k, l -> p.text(cols[1] + 4f, by + k * 9.5f, 7.5f, l, ink) }
            p.text(cols[2] + 4f, by, 7.5f, ellipsize(doc.name, 7.5f, 84f), ink)
            p.text(cols[3] + 4f, by, 7.5f, ellipsize(pin.assignee, 7.5f, 50f), ink)
            val overdue = (pin.status == PinStatus.OPEN || pin.status == PinStatus.IN_PROGRESS) && (pin.dueDate ?: Long.MAX_VALUE) < System.currentTimeMillis()
            p.text(cols[4] + 4f, by, 7.5f, pin.dueDate?.let { dateOf(it) } ?: "—", if (overdue) 0xFFD93F3F.toInt() else ink, bold = overdue)
            val st = pin.status.label(true)
            p.fillRect(cols[5] + 4f, flow.y + 3f, TextMetrics.width(st, 7f, true) + 8f, 10f, statusColor(pin.status))
            p.text(cols[5] + 8f, flow.y + 10.5f, 7f, st, 0xFFFFFFFF.toInt(), bold = true)
            flow.y += rowH
        }
    }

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

    private fun writeExcel(data: ExportData, assets: Assets, file: File) {
        val fields = data.fields
        val maxPhotos = data.pins.values.flatten().maxOfOrNull { data.photos[it.id].orEmpty().size }?.coerceIn(0, 4) ?: 0
        val obsRows = mutableListOf<List<Cell>>()
        val obsImages = mutableListOf<SheetImage>()
        val photoRows = mutableListOf<List<Cell>>()
        val measureRows = mutableListOf<List<Cell>>()
        val planRows = mutableListOf<List<Cell>>()
        val textCols = 12 + fields.size
        val imgH = 136
        data.documents.forEach { doc ->
            val folder = data.folderPath(doc)
            val pins = data.pins[doc.id].orEmpty().sortedBy { it.number }
            pins.forEach { pin ->
                val photos = data.photos[pin.id].orEmpty()
                val row = obsRows.size + 1
                obsRows += listOf(
                    pin.rfiCode?.let { cell(it) } ?: cell(pin.number), cell(if (pin.isRfi) "RFI" else "Observación"),
                    cell(doc.name), cell(folder), cell(pin.pageIndex + 1),
                    cell(pin.title), cell(pin.status.label(pin.isRfi)), cell(pin.priority.label()), cell(pin.assignee),
                    cell(pin.dueDate?.let { dateOf(it) }), cell(pin.note), cell(pin.answer),
                ) + fields.map { f ->
                    val raw = data.values[pin.id]?.get(f.id)
                    val number = if (f.type == FieldType.NUMBER) raw?.replace(',', '.')?.toDoubleOrNull() else null
                    if (number != null) cell(number) else cell(raw?.let { fieldValue(f, it) })
                } + listOf(cell("")) + List(maxPhotos) { cell("") } + listOf(
                    cell(photos.joinToString("\n") { it.caption }.trim()),
                    cell(dateTimeOf(pin.createdAt)),
                )
                assets.crops[pin.id]?.let { crop -> obsImages += SheetImage(row, textCols, 204, imgH) { crop.readBytes() } }
                photos.take(maxPhotos).forEachIndexed { k, photo ->
                    val (w, h) = if (photo.width > 0 && photo.height > 0) photo.width to photo.height else 4 to 3
                    val dw = (imgH * w / h).coerceAtMost(200)
                    val dh = (dw * h / w).coerceAtMost(imgH)
                    obsImages += SheetImage(row, textCols + 1 + k, dw, dh) {
                        File(photo.thumbnailPath).takeIf { it.exists() }?.readBytes() ?: photoJpeg(photo)?.first
                    }
                }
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
                )
            }
            planRows += listOf(
                cell(doc.name), cell(folder), cell(doc.pageCount), cell(doc.revision), cell(dateOf(doc.importedAt)),
                cell(pins.size), cell(pins.count { it.status == PinStatus.OPEN || it.status == PinStatus.IN_PROGRESS }),
                cell(data.measurements[doc.id].orEmpty().size),
            )
        }
        val rfiRows = data.rfis.map { (doc, pin) ->
            listOf(
                cell(pin.rfiCode), cell(doc.name), cell(data.folderPath(doc)), cell(pin.pageIndex + 1),
                cell(pin.title), cell(pin.note), cell(pin.assignee), cell(dateOf(pin.createdAt)),
                cell(pin.dueDate?.let { dateOf(it) }), cell(pin.status.label(true)), cell(pin.answer),
                cell(pin.answeredBy), cell(pin.answeredAt?.let { dateOf(it) }), cell(daysOpen(pin)),
            )
        }
        val rfiSheet = if (rfiRows.isEmpty()) emptyList() else listOf(
            Sheet(
                "RFI",
                listOf("RFI", "Plano", "Especialidad", "Hoja", "Asunto", "Pregunta", "Responde", "Emitida", "Fecha límite", "Estado", "Respuesta", "Respondido por", "Fecha respuesta", "Días"),
                listOf(9, 24, 20, 6, 26, 44, 18, 11, 12, 13, 44, 18, 13, 6),
                rfiRows,
            ),
        )
        val historyRows = data.documents.flatMap { doc ->
            data.pins[doc.id].orEmpty().sortedBy { it.number }.flatMap { pin ->
                data.events[pin.id].orEmpty().map { e ->
                    listOf(
                        pin.rfiCode?.let { cell(it) } ?: cell(pin.number), cell(doc.name), cell(pin.title),
                        cell(dateTimeOf(e.createdAt)), cell(e.type.label(pin.isRfi)),
                        cell(if (e.type == PinEventType.ASSIGNED) e.text else e.author),
                        cell(if (e.type == PinEventType.STATUS || e.type == PinEventType.ASSIGNED) "" else e.text),
                        cell(e.status?.label(pin.isRfi)),
                        cell(data.attachments[e.id].orEmpty().joinToString(", ") { it.name }),
                    )
                }
            }
        }
        val extraSheets = buildList {
            if (historyRows.isNotEmpty()) add(
                Sheet(
                    "Historial",
                    listOf("N°", "Plano", "Título", "Fecha", "Tipo", "Quién", "Detalle", "Estado", "Adjuntos"),
                    listOf(9, 24, 26, 16, 16, 22, 50, 13, 36),
                    historyRows,
                ),
            )
            if (data.people.isNotEmpty()) add(
                Sheet(
                    "Responsables",
                    listOf("Nombre", "Especialidad", "Cargo", "Empresa", "Teléfono", "Correo", "Asignadas", "Pendientes"),
                    listOf(26, 22, 20, 22, 14, 28, 11, 11),
                    data.people.filter { it.name.isNotBlank() }.map { person ->
                        val mine = data.pins.values.flatten().filter { it.assignee.trim().equals(person.name.trim(), ignoreCase = true) }
                        listOf(
                            cell(person.name), cell(person.specialtyId?.let { data.folders[it]?.name }), cell(person.role), cell(person.company),
                            cell(person.phone), cell(person.email), cell(mine.size),
                            cell(mine.count { it.status == PinStatus.OPEN || it.status == PinStatus.IN_PROGRESS }),
                        )
                    },
                ),
            )
        }
        val sheets = rfiSheet + listOf(
            Sheet(
                "Observaciones",
                listOf("N°", "Tipo", "Plano", "Especialidad", "Hoja", "Título", "Estado", "Prioridad", "Responsable", "Fecha límite", "Nota / pregunta", "Respuesta") +
                    fields.map { it.name } + listOf("Ubicación") + List(maxPhotos) { "Foto ${it + 1}" } + listOf("Leyendas", "Creado"),
                listOf(9, 11, 24, 20, 6, 26, 13, 10, 16, 12, 40, 36) + fields.map { 16 } + listOf(30) + List(maxPhotos) { 30 } + listOf(30, 16),
                obsRows,
                rowHeight = 110f,
                images = obsImages,
            ),
            Sheet("Mediciones", listOf("Plano", "Especialidad", "Hoja", "Tipo", "Etiqueta", "Valor", "Unidad", "Escala"), listOf(28, 24, 7, 12, 28, 12, 8, 10), measureRows),
            Sheet("Planos", listOf("Plano", "Especialidad", "Hojas", "Revisión", "Importado", "Observaciones", "Pendientes", "Mediciones"), listOf(30, 30, 8, 10, 12, 14, 12, 12), planRows),
            Sheet("Fotos (ZIP)", listOf("Plano", "N°", "Observación", "Archivo en el ZIP", "Leyenda", "Fecha"), listOf(28, 6, 32, 44, 36, 17), photoRows),
        ) + extraSheets
        file.outputStream().buffered().use { XlsxWriter.write(sheets, it) }
    }

    // ---------------------------------------------------------------- HTML

    private fun hex(c: Int) = "#%06X".format(c and 0xFFFFFF)

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun dataUri(bytes: ByteArray) = "data:image/jpeg;base64," + Base64.getEncoder().encodeToString(bytes)

    /** Un solo archivo .html con las imágenes incluidas: se abre en el navegador del celular o la PC. */
    private fun writeHtml(data: ExportData, assets: Assets, file: File, progress: (String) -> Unit) {
        file.bufferedWriter(Charsets.UTF_8).use { w ->
            val all = data.pins.values.flatten()
            w.write("<!doctype html><html lang=\"es\"><head><meta charset=\"utf-8\">")
            w.write("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">")
            w.write("<title>Informe · ${esc(data.project.name)}</title><style>$HTML_CSS")
            PinStatus.entries.forEach { st -> w.write(".s-${st.name}{--c:${hex(statusColor(st))}}") }
            w.write("</style></head><body>")

            // Portada y filtros
            w.write("<header class=\"cover\"><p class=\"kicker\">INFORME DE OBSERVACIONES Y RFI</p><h1>${esc(data.project.name)}</h1>")
            if (data.project.client.isNotBlank()) w.write("<p class=\"client\">${esc(data.project.client)}</p>")
            w.write("<p class=\"date\">Emitido el ${LocalDate.now().format(DATE)}</p></header><main>")
            if (data.project.description.isNotBlank()) w.write("<p class=\"desc\">${esc(data.project.description)}</p>")
            w.write("<div class=\"stats\">")
            listOf(
                "Planos" to data.documents.size, "Observaciones" to all.count { !it.isRfi },
                "RFI" to all.count { it.isRfi },
                "Mediciones" to data.measurementCount, "Fotos" to data.photos.values.sumOf { it.size },
            ).forEach { (k, v) -> w.write("<div><b>$v</b><span>$k</span></div>") }
            w.write("</div><div class=\"filters\"><span>Mostrar:</span>")
            PinStatus.entries.forEach { st ->
                w.write("<label class=\"chip s-${st.name}\"><input type=\"checkbox\" checked data-s=\"${st.name}\"><i></i>${esc(st.label())} (${all.count { it.status == st }})</label>")
            }
            w.write("</div><nav><h2>Planos</h2><ul>")
            val withContent = data.documents.filter { data.hasContent(it) }
            withContent.forEach { d ->
                w.write("<li><a href=\"#d-${d.id}\">${esc(d.name)}</a> <small>${esc(data.folderPath(d))} · ${data.pins[d.id].orEmpty().size} obs.</small></li>")
            }
            w.write("</ul></nav>")
            htmlRfiTable(w, data)

            withContent.forEachIndexed { i, doc ->
                progress("Armando HTML: plano ${i + 1} de ${withContent.size}")
                val pins = data.pins[doc.id].orEmpty()
                val measures = data.measurements[doc.id].orEmpty()
                val indices = data.pageIndices(doc)
                w.write("<section class=\"doc\" id=\"d-${doc.id}\">")
                for (pageIndex in indices) {
                    val page = data.pages[doc.id to pageIndex] ?: continue
                    val pagePins = pins.filter { it.pageIndex == pageIndex }.sortedBy { it.number }
                    val pageMeasures = measures.filter { it.pageIndex == pageIndex }
                    val title = if (doc.pageCount > 1) "${doc.name} · Hoja ${pageIndex + 1}" else doc.name
                    val scale = data.scales[doc.id to pageIndex]?.let { it.ratioLabel.ifBlank { "1:" + MeasureMath.ratioOf(it.metersPerPoint).roundToInt() } }
                    w.write("<h2>${esc(title)}</h2><p class=\"sub\">${esc(data.folderPath(doc))}${scale?.let { " · Escala $it" } ?: ""} · ${pagePins.size} observaciones")
                    if (pageMeasures.isNotEmpty()) w.write(" · ${pageMeasures.size} mediciones")
                    w.write("</p>")

                    // Plano con pines y mediciones
                    val ratio = page.heightPt / page.widthPt
                    w.write("<div class=\"plan\" style=\"aspect-ratio:${page.widthPt}/${page.heightPt}\">")
                    assets.plans[doc.id to pageIndex]?.let { w.write("<img class=\"zoom\" alt=\"\" src=\"${dataUri(it.readBytes())}\">") }
                    if (pageMeasures.isNotEmpty()) {
                        val vh = 1000f * ratio
                        w.write("<svg viewBox=\"0 0 1000 ${"%.1f".format(Locale.US, vh)}\" preserveAspectRatio=\"none\">")
                        pageMeasures.forEach { m ->
                            val pts = MeasureMath.decode(m.points)
                            if (pts.isEmpty()) return@forEach
                            val coords = pts.joinToString(" ") { "%.1f,%.1f".format(Locale.US, it.x * 1000, it.y * vh) }
                            if (m.type == MeasurementType.AREA) w.write("<polygon class=\"area\" points=\"$coords\"/>")
                            else w.write("<polyline class=\"len\" points=\"$coords\"/>")
                        }
                        w.write("</svg>")
                        pageMeasures.forEach { m ->
                            val pts = MeasureMath.decode(m.points)
                            if (pts.isEmpty()) return@forEach
                            val (ax, ay) = when (m.type) {
                                MeasurementType.AREA -> pts.map { it.x }.average().toFloat() to pts.map { it.y }.average().toFloat()
                                MeasurementType.DISTANCE -> (pts.first().x + pts.last().x) / 2 to (pts.first().y + pts.last().y) / 2
                                MeasurementType.POLYLINE -> pts.last().x to pts.last().y
                            }
                            val label = if (m.label.isBlank()) display(m) else "${m.label}: ${display(m)}"
                            w.write("<span class=\"mlabel\" style=\"left:${pct(ax)};top:${pct(ay)}\">${esc(label)}</span>")
                        }
                    }
                    pagePins.forEach { pin ->
                        val cls = if (pin.isRfi) "pin rfi" else "pin"
                        w.write("<a class=\"$cls s-${pin.status.name}\" data-s=\"${pin.status.name}\" href=\"#o-${pin.id}\" style=\"left:${pct(pin.x)};top:${pct(pin.y)}\">${shownNumber(pin)}</a>")
                    }
                    w.write("</div>")

                    // Fichas
                    pagePins.forEach { pin -> htmlPin(w, data, assets, doc, page, pin) }
                }
                w.write("</section>")
            }

            // Tabla de mediciones
            val rows = data.documents.flatMap { d -> data.measurements[d.id].orEmpty().map { d to it } }
            if (rows.isNotEmpty()) {
                w.write("<section class=\"doc\"><h2>Mediciones</h2><div class=\"tbl\"><table><thead><tr><th>Plano</th><th>Hoja</th><th>Tipo</th><th>Etiqueta</th><th>Valor</th></tr></thead><tbody>")
                rows.forEach { (d, m) ->
                    w.write("<tr><td>${esc(d.name)}</td><td>${m.pageIndex + 1}</td><td>${typeLabel(m.type)}</td><td>${esc(m.label)}</td><td class=\"num\">${esc(display(m))}</td></tr>")
                }
                w.write("</tbody></table></div></section>")
            }
            w.write("</main><footer>${esc(data.project.name)} · Generado con AcroDrawPDF</footer>")
            w.write("<div id=\"lb\" hidden><img alt=\"\"></div><script>$HTML_JS</script></body></html>")
        }
    }

    private fun htmlRfiTable(w: java.io.Writer, data: ExportData) {
        val rows = data.rfis
        if (rows.isEmpty()) return
        val now = System.currentTimeMillis()
        w.write("<section class=\"doc\"><h2>Registro de RFI</h2><div class=\"tbl\"><table><thead><tr><th>RFI</th><th>Asunto</th><th>Plano</th><th>Responde</th><th>Vence</th><th>Estado</th><th>Días</th></tr></thead><tbody>")
        rows.forEach { (d, pin) ->
            val open = pin.status == PinStatus.OPEN || pin.status == PinStatus.IN_PROGRESS
            val overdue = open && (pin.dueDate ?: Long.MAX_VALUE) < now
            w.write("<tr class=\"s-${pin.status.name}\" data-s=\"${pin.status.name}\"><td><a href=\"#o-${pin.id}\"><b>${esc(pin.rfiCode ?: "")}</b></a></td>")
            w.write("<td>${esc(pin.title.ifBlank { pin.note }.take(140))}</td><td>${esc(d.name)}</td><td>${esc(pin.assignee)}</td>")
            w.write("<td${if (overdue) " class=\"late\"" else ""}>${pin.dueDate?.let { dateOf(it) } ?: "—"}</td>")
            w.write("<td><span class=\"badge\">${esc(pin.status.label(true))}</span></td><td class=\"num\">${daysOpen(pin)}</td></tr>")
        }
        w.write("</tbody></table></div></section>")
    }

    private fun pct(v: Float) = "%.3f%%".format(Locale.US, v * 100)

    private fun htmlPin(w: java.io.Writer, data: ExportData, assets: Assets, doc: DocumentEntity, page: PageEntity, pin: PinEntity) {
        val st = pin.status
        val rfi = if (pin.isRfi) " rfi" else ""
        w.write("<article class=\"obs$rfi s-${st.name}\" data-s=\"${st.name}\" id=\"o-${pin.id}\">")
        w.write("<div class=\"head\"><span class=\"num\">${shownNumber(pin)}</span><h3>${esc(pinTitle(pin))}</h3><span class=\"badge\">${esc(st.label(pin.isRfi))}</span></div>")
        // Recuadro rojo: todo lo de la observación o pregunta.
        w.write("<div class=\"blk ask\"><h4>${if (pin.isRfi) "Pregunta" else "Observación"}</h4>")
        w.write("<p class=\"meta\">${esc(pinMeta(doc, page, pin))}</p>")
        w.write("<p class=\"note\">${esc(pin.note.ifBlank { "Sin descripción." })}</p>")
        val fields = pinFields(data, pin)
        if (fields.isNotEmpty()) {
            w.write("<dl>")
            fields.forEach { (k, v) -> w.write("<dt>${esc(k)}</dt><dd>${esc(v)}</dd>") }
            w.write("</dl>")
        }
        val photos = data.photos[pin.id].orEmpty()
        val crop = assets.crops[pin.id]
        if (crop != null || photos.isNotEmpty()) {
            w.write("<div class=\"row\">")
            if (crop != null) w.write("<figure class=\"loc\"><img class=\"zoom\" alt=\"Ubicación\" src=\"${dataUri(crop.readBytes())}\"><figcaption>Ubicación en el plano</figcaption></figure>")
            w.write("<div class=\"photos\">")
            photos.forEach { photo ->
                val bytes = photoJpeg(photo)?.first ?: return@forEach
                w.write("<figure><img class=\"zoom\" loading=\"lazy\" alt=\"\" src=\"${dataUri(bytes)}\">")
                if (photo.caption.isNotBlank()) w.write("<figcaption>${esc(photo.caption)}</figcaption>")
                w.write("</figure>")
            }
            w.write("</div></div>")
        }
        w.write("</div>")
        // Recuadros verdes: respuesta o subsanaciones.
        if (pin.isRfi) {
            val answer = pin.answer?.takeIf { it.isNotBlank() }
            if (answer != null) {
                w.write("<div class=\"blk fix\"><h4>Respuesta</h4>")
                answerMeta(pin)?.let { w.write("<p class=\"meta\">${esc(it)}</p>") }
                w.write("<p class=\"note\">${esc(answer)}</p></div>")
            } else {
                w.write("<div class=\"blk wait\"><h4>Respuesta</h4><p class=\"pending\">Sin respuesta todavía</p></div>")
            }
        }
        val fixes = data.events[pin.id].orEmpty().filter { it.type == PinEventType.FIX }
        fixes.forEachIndexed { i, e ->
            w.write("<div class=\"blk fix\"><h4>Subsanación${if (fixes.size > 1) " ${i + 1}" else ""}</h4>")
            w.write("<p class=\"meta\">${esc(dateTimeOf(e.createdAt) + if (e.author.isNotBlank()) " · " + e.author else "")}" +
                "${e.status?.let { " · quedó " + esc(it.label(pin.isRfi).lowercase()) } ?: ""}</p>")
            if (e.text.isNotBlank()) w.write("<p class=\"note\">${esc(e.text)}</p>")
            val files = data.attachments[e.id].orEmpty()
            val pics = files.filter { it.isPhoto }
            if (pics.isNotEmpty()) {
                w.write("<div class=\"thumbs\">")
                pics.forEach { a ->
                    val bytes = photoJpeg(PhotoEntity(id = a.id, pinId = pin.id, filePath = a.filePath, thumbnailPath = a.thumbnailPath ?: a.filePath, width = a.width, height = a.height))?.first
                    if (bytes != null) w.write("<img class=\"zoom\" loading=\"lazy\" alt=\"\" src=\"${dataUri(bytes)}\">")
                }
                w.write("</div>")
            }
            files.filter { !it.isPhoto }.takeIf { it.isNotEmpty() }?.let { f ->
                w.write("<p class=\"files\">Archivos: ${f.joinToString(", ") { esc(it.name) }} <small>(van en el ZIP, carpeta adjuntos)</small></p>")
            }
            w.write("</div>")
        }
        if (!pin.isRfi && fixes.isEmpty()) {
            w.write("<div class=\"blk wait\"><h4>Subsanación</h4><p class=\"pending\">Pendiente</p></div>")
        }
        val history = historyOf(data, pin)
        if (history.isNotEmpty()) {
            w.write("<details class=\"hist\"><summary>Historial (${history.size})</summary><ul>")
            history.forEach { w.write("<li>${esc(it)}</li>") }
            w.write("</ul></details>")
        }
        w.write("</article>")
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
        private const val HTML_CSS = ":root{--ink:#1B1F27;--mut:#5F6673;--brand:#1F4E8C;--rule:#D5D9E0;--bg:#F3F5F8}" +
            "*{box-sizing:border-box}body{margin:0;font:15px/1.45 system-ui,-apple-system,Segoe UI,Roboto,sans-serif;color:var(--ink);background:var(--bg)}" +
            ".cover{background:var(--brand);color:#fff;padding:32px 20px}.cover h1{margin:6px 0;font-size:28px}.kicker{margin:0;font-size:12px;letter-spacing:.08em;color:#BFD3F0;font-weight:700}" +
            ".client{margin:0;color:#DDE7F5}.date{margin:10px 0 0;font-size:13px;color:#BFD3F0}" +
            "main{max-width:1100px;margin:0 auto;padding:16px}.desc{color:var(--mut)}" +
            ".stats{display:grid;grid-template-columns:repeat(4,1fr);gap:10px;margin:12px 0}.stats div{background:#fff;border-radius:12px;padding:12px}.stats b{display:block;font-size:24px;color:var(--brand)}.stats span{font-size:12px;color:var(--mut)}" +
            ".filters{display:flex;flex-wrap:wrap;gap:8px;align-items:center;margin:8px 0 16px}.chip{display:flex;gap:6px;align-items:center;background:#fff;border-radius:20px;padding:6px 12px;font-size:13px;cursor:pointer}.chip input{display:none}.chip i{width:10px;height:10px;border-radius:50%;background:var(--c)}.chip:has(input:not(:checked)){opacity:.45}" +
            "nav{background:#fff;border-radius:12px;padding:8px 16px}nav h2{font-size:16px}nav ul{padding-left:18px}nav small{color:var(--mut)}a{color:var(--brand)}" +
            ".doc{margin-top:24px}.doc h2{margin:24px 0 2px;font-size:20px}.sub{margin:0 0 10px;color:var(--mut);font-size:13px}" +
            ".plan{position:relative;background:#fff;border:1px solid var(--rule);width:100%}.plan img{width:100%;height:100%;display:block}.plan svg{position:absolute;inset:0;width:100%;height:100%;pointer-events:none}" +
            ".area{fill:rgba(224,122,31,.2);stroke:#E07A1F;stroke-width:2;vector-effect:non-scaling-stroke}.len{fill:none;stroke:#E07A1F;stroke-width:2;vector-effect:non-scaling-stroke}" +
            ".mlabel{position:absolute;transform:translate(-50%,-50%);background:#E07A1F;color:#fff;font-size:11px;font-weight:700;padding:1px 6px;border-radius:6px;white-space:nowrap}" +
            ".pin{position:absolute;transform:translate(-50%,-50%);width:24px;height:24px;border-radius:50%;background:var(--c);border:2px solid #fff;color:#fff;font:700 11px/20px system-ui;text-align:center;text-decoration:none;box-shadow:0 1px 3px rgba(0,0,0,.35)}" +
            ".obs{background:#fff;border-radius:14px;padding:14px 16px;margin:14px 0;border-left:5px solid var(--c);scroll-margin-top:12px}.obs:target{box-shadow:0 0 0 3px var(--c)}" +
            ".head{display:flex;gap:10px;align-items:center}.head h3{margin:0;font-size:17px;flex:1}.num{width:28px;height:28px;border-radius:50%;background:var(--c);color:#fff;font-weight:700;display:grid;place-items:center;flex:none}" +
            ".badge{background:var(--c);color:#fff;font-size:12px;font-weight:700;padding:3px 10px;border-radius:10px}.meta{color:var(--mut);font-size:13px;margin:6px 0}.note{white-space:pre-wrap;margin:6px 0}" +
            "dl{display:grid;grid-template-columns:max-content 1fr;gap:2px 12px;font-size:14px;margin:6px 0}dt{color:var(--mut)}dd{margin:0}" +
            ".row{display:grid;grid-template-columns:minmax(0,2fr) minmax(0,3fr);gap:14px;margin-top:10px;align-items:start}figure{margin:0 0 10px}figure img{width:100%;border-radius:8px;display:block;cursor:zoom-in}figcaption{font-size:12px;color:var(--mut);margin-top:3px}" +
            ".tbl{overflow-x:auto;background:#fff;border-radius:12px}table{border-collapse:collapse;width:100%;font-size:14px}th{background:var(--brand);color:#fff;text-align:left;padding:8px}td{padding:7px 8px;border-top:1px solid var(--rule)}.num{text-align:right}td.num{font-weight:700}" +
            ".blk{border-left:4px solid var(--b);background:var(--t);border-radius:0 10px 10px 0;padding:8px 12px;margin:10px 0}.blk h4{margin:0 0 2px;font-size:12px;letter-spacing:.06em;text-transform:uppercase;color:var(--b)}.blk .note{margin:2px 0}" +
            ".ask{--b:#C0392B;--t:#FDF1F0}.fix{--b:#23824A;--t:#EFF8F2}.wait{--b:#7A808C;--t:#F4F5F7}.thumbs{display:flex;flex-wrap:wrap;gap:6px;margin-top:6px}.thumbs img{width:120px;height:90px;object-fit:cover;border-radius:6px;cursor:zoom-in}.files{font-size:13px;margin:6px 0 0}" +
            ".hist{margin:8px 0;font-size:14px}.hist summary{cursor:pointer;color:var(--brand);font-weight:600}.hist ul{margin:6px 0;padding-left:18px}.hist li{margin:2px 0}" +
            ".pin.rfi{border-radius:5px}.obs.rfi .num{border-radius:6px}.qa h4{margin:10px 0 2px;font-size:12px;letter-spacing:.06em;text-transform:uppercase;color:var(--brand)}" +
            ".pending{margin:4px 0;color:#D93F3F;font-style:italic}td.late{color:#D93F3F;font-weight:700}td .badge{background:var(--c);white-space:nowrap}" +
            "footer{text-align:center;color:var(--mut);font-size:12px;padding:24px}" +
            "#lb{position:fixed;inset:0;background:rgba(0,0,0,.92);overflow:auto;z-index:9;cursor:zoom-out}#lb img{display:block;min-width:100%;max-width:none}" +
            ".hide{display:none!important}@media(max-width:640px){.stats{grid-template-columns:repeat(2,1fr)}.row{grid-template-columns:1fr}.pin{width:20px;height:20px;font-size:10px;line-height:16px}}" +
            "@media print{.filters,nav,#lb{display:none}.obs{break-inside:avoid}}"

        private const val HTML_JS = "document.querySelectorAll('.filters input').forEach(function(c){c.onchange=function(){" +
            "document.querySelectorAll('[data-s=\"'+c.dataset.s+'\"]').forEach(function(e){if(e!==c)e.classList.toggle('hide',!c.checked)})}});" +
            "var lb=document.getElementById('lb'),li=lb.querySelector('img');" +
            "document.querySelectorAll('img.zoom').forEach(function(i){i.onclick=function(){li.src=i.src;li.style.width=i.closest('.plan')?'250%':'100%';lb.hidden=false}});" +
            "lb.onclick=function(){lb.hidden=true;li.src=''};"

        private val DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy")
        private val DATE_TIME = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")

        /** Como [safeName] pero conserva la extensión y los puntos del nombre de archivo. */
        fun safeFileName(s: String) = s.replace(Regex("""[\\/:*?"<>|]+"""), "_").trim().take(80).ifBlank { "archivo" }

        fun safeName(s: String) = s.replace(Regex("""[\\/:*?"<>|\s]+"""), "_").trim('_').take(60).ifBlank { "proyecto" }

        fun photoZipName(doc: DocumentEntity, pin: PinEntity, index: Int) =
            "fotos/${safeName(doc.name)}/obs-${pin.number.toString().padStart(3, '0')}-${index + 1}.jpg"
    }
}
