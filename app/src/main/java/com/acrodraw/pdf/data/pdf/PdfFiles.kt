package com.acrodraw.pdf.data.pdf

import android.content.Context
import java.io.File

/** Ubicación de los archivos privados de la app. Nada depende de archivos externos del usuario. */
object PdfFiles {
    fun pdf(context: Context, documentId: String) = File(context.filesDir, "pdfs").apply { mkdirs() }.resolve("$documentId.pdf")
    fun thumbnail(context: Context, documentId: String) = File(context.filesDir, "thumbs").apply { mkdirs() }.resolve("$documentId.png")
}
