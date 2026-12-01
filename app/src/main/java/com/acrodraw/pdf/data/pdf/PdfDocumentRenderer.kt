package com.acrodraw.pdf.data.pdf

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File

/**
 * Envoltura segura de [PdfRenderer]: solo admite una página abierta a la vez, así que
 * todas las llamadas pasan por un mutex y se ejecutan fuera del hilo principal.
 */
class PdfDocumentRenderer(file: File, markerDir: File? = file.parentFile) : Closeable {
    // Si el proceso murió mientras se renderizaba una región con matriz (fallo nativo del
    // motor PDF en algunos equipos), queda el marcador y desde entonces se usa el modo seguro.
    private val marker = markerDir?.let { File(it, ".render_region_en_curso") }
    private val safeFlag = markerDir?.let { File(it, ".render_region_seguro") }
    private val safeMode: Boolean = run {
        if (marker?.exists() == true) {
            runCatching { safeFlag?.createNewFile(); marker?.delete() }
        }
        safeFlag?.exists() == true
    }
    private var cachedPage: Pair<Int, Bitmap>? = null
    private val fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private val renderer = PdfRenderer(fd)
    private val mutex = Mutex()
    @Volatile private var closed = false

    val pageCount: Int get() = renderer.pageCount

    /** Tamaño de cada página en puntos PDF (1/72 de pulgada). */
    suspend fun pageSizes(): List<Pair<Int, Int>> = mutex.withLock {
        withContext(Dispatchers.IO) {
            (0 until renderer.pageCount).map { i -> renderer.openPage(i).use { it.width to it.height } }
        }
    }

    /** Renderiza la página completa con el ancho indicado en píxeles. */
    suspend fun renderPage(index: Int, widthPx: Int): Bitmap? = withPage(index) { page ->
        val w = widthPx.coerceAtLeast(1)
        val h = (w.toFloat() * page.height / page.width).toInt().coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.WHITE)
        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        bitmap
    }

    /**
     * Renderiza solo una región de la página, para ver nítido con zoom alto.
     * [scale] = píxeles de salida por punto PDF; [leftPt], [topPt] = esquina de la región en puntos.
     */
    suspend fun renderRegion(index: Int, outW: Int, outH: Int, scale: Float, leftPt: Float, topPt: Float): Bitmap? =
        withPage(index) { page ->
            if (safeMode) return@withPage renderRegionSafe(index, page, outW, outH, scale, leftPt, topPt)
            // Con zoom muy alto la página "virtual" mide decenas de miles de píxeles y el
            // motor de PDF del sistema puede cerrarse. Se limita la escala y la región sale
            // con menos píxeles; quien la dibuja la estira al tamaño pedido.
            val maxScale = MAX_PAGE_PX / maxOf(page.width, page.height).coerceAtLeast(1)
            val s = minOf(scale, maxScale)
            val f = s / scale
            val w = (outW * f).toInt().coerceIn(1, MAX_BITMAP_SIDE)
            val h = (outH * f).toInt().coerceIn(1, MAX_BITMAP_SIDE)
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(Color.WHITE)
            val matrix = Matrix().apply {
                postScale(s, s)
                postTranslate(-leftPt * s, -topPt * s)
            }
            runCatching { marker?.createNewFile() }
            try {
                page.render(bitmap, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            } finally {
                runCatching { marker?.delete() }
            }
            bitmap
        }

    /** Modo seguro: recorta de una página completa renderizada sin matriz (y en caché). */
    private fun renderRegionSafe(index: Int, page: PdfRenderer.Page, outW: Int, outH: Int, scale: Float, leftPt: Float, topPt: Float): Bitmap {
        val full = cachedPage?.takeIf { it.first == index }?.second ?: run {
            val w = SAFE_PAGE_PX.coerceAtMost(page.width * 4)
            val h = (w.toFloat() * page.height / page.width).toInt().coerceAtLeast(1)
            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
                it.eraseColor(Color.WHITE)
                page.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                cachedPage = index to it
            }
        }
        val fs = full.width.toFloat() / page.width
        val w = (outW / scale * fs).toInt().coerceIn(1, MAX_BITMAP_SIDE)
        val h = (outH / scale * fs).toInt().coerceIn(1, MAX_BITMAP_SIDE)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.eraseColor(Color.WHITE)
        Canvas(out).drawBitmap(full, -leftPt * fs, -topPt * fs, null)
        return out
    }

    private suspend fun <T> withPage(index: Int = 0, block: (PdfRenderer.Page) -> T): T? = mutex.withLock {
        if (closed || index !in 0 until renderer.pageCount) return@withLock null
        withContext(Dispatchers.IO) {
            try {
                renderer.openPage(index).use(block)
            } catch (e: OutOfMemoryError) {
                null
            } catch (e: RuntimeException) {
                null
            }
        }
    }

    override fun close() {
        closed = true
        // Espera a que termine un render en curso antes de cerrar.
        while (!mutex.tryLock()) Thread.sleep(5)
        try {
            renderer.close()
            fd.close()
        } finally {
            mutex.unlock()
        }
    }
}

/** Lado máximo de la página completa a la escala de render (px). */
private const val MAX_PAGE_PX = 12_000f

/** Ancho de la página completa en modo seguro (px). */
private const val SAFE_PAGE_PX = 2_400

/** Lado máximo de un bitmap de región (px). */
private const val MAX_BITMAP_SIDE = 4_096
