package com.acrodraw.pdf.data.pdf

import android.graphics.Bitmap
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
class PdfDocumentRenderer(file: File) : Closeable {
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
            val bitmap = Bitmap.createBitmap(outW.coerceAtLeast(1), outH.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(Color.WHITE)
            val matrix = Matrix().apply {
                postScale(scale, scale)
                postTranslate(-leftPt * scale, -topPt * scale)
            }
            page.render(bitmap, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            bitmap
        }

    private suspend fun <T> withPage(index: Int = 0, block: (PdfRenderer.Page) -> T): T? = mutex.withLock {
        if (closed || index !in 0 until renderer.pageCount) return@withLock null
        withContext(Dispatchers.IO) { renderer.openPage(index).use(block) }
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
