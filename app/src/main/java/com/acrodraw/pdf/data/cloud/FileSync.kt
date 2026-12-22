package com.acrodraw.pdf.data.cloud

import android.content.Context
import android.graphics.Bitmap
import androidx.sqlite.db.SupportSQLiteDatabase
import com.acrodraw.pdf.data.db.AcroDrawDatabase
import com.acrodraw.pdf.data.pdf.PdfDocumentRenderer
import com.acrodraw.pdf.data.pdf.PdfFiles
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import org.json.JSONObject
import java.io.File
import java.net.URLConnection
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Planos (PDF), fotos y adjuntos. Los archivos no pasan por la API: se pide una URL firmada
 * y se suben o bajan directo al almacenamiento de Neon.
 *
 * Cada archivo se identifica por su ruta dentro de la carpeta privada de la app
 * (p. ej. `pdfs/<id>.pdf`), que es la misma en todos los teléfonos.
 */
@Singleton
class FileSync @Inject constructor(
    @ApplicationContext private val context: Context,
    private val room: AcroDrawDatabase,
) {
    private val db: SupportSQLiteDatabase get() = room.openHelper.writableDatabase
    private val root: File get() = context.filesDir

    /** Resultado de una pasada: cuántos archivos no se pudieron mover. */
    data class Result(val uploaded: Int, val downloaded: Int, val failed: Int)

    /** Sube lo que aún no está en la nube y baja lo que falta en este teléfono. */
    suspend fun run(api: String, headers: suspend () -> Map<String, String>): Result {
        var up = 0
        var down = 0
        var failed = 0
        for (path in referencedPaths()) {
            val file = File(path)
            val rel = relativePath(root, file) ?: continue
            try {
                if (file.exists()) {
                    if (!isUploaded(rel, file.length())) {
                        upload(api, headers(), rel, file)
                        up++
                    }
                } else if (download(api, headers(), rel, file)) {
                    markUploaded(rel, file.length()) // ya está en la nube
                    down++
                }
            } catch (e: Exception) {
                failed++
            }
        }
        makeThumbnails()
        return Result(up, down, failed)
    }

    /** Los planos que llegan de la web o de otro teléfono no traen miniatura: se dibuja aquí la primera hoja. */
    private suspend fun makeThumbnails() {
        val docs = db.query("SELECT id, filePath, firstPage FROM documents WHERE deletedAt IS NULL").use { c ->
            buildList { while (c.moveToNext()) add(Triple(c.getString(0), File(c.getString(1)), c.getInt(2))) }
        }
        for ((id, pdf, firstPage) in docs) {
            val thumb = PdfFiles.thumbnail(context, id)
            if (thumb.exists() || !pdf.exists()) continue
            try {
                PdfDocumentRenderer(pdf).use { renderer ->
                    val image = renderer.renderPage(firstPage, 480) ?: return@use
                    thumb.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    image.recycle()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                thumb.delete() // un PDF dañado no debe detener la sincronización
            }
        }
    }

    /** Al cambiar de cuenta se olvida qué se subió. */
    fun forget() {
        db.execSQL("DELETE FROM file_sync")
    }

    /** Rutas de archivos de filas vigentes (sin borrar). */
    private fun referencedPaths(): Set<String> = buildSet {
        val queries = listOf(
            "SELECT filePath FROM documents WHERE deletedAt IS NULL",
            "SELECT thumbnailPath FROM photos WHERE deletedAt IS NULL",
            "SELECT filePath FROM photos WHERE deletedAt IS NULL",
            "SELECT thumbnailPath FROM attachments WHERE deletedAt IS NULL AND thumbnailPath IS NOT NULL",
            "SELECT filePath FROM attachments WHERE deletedAt IS NULL",
        )
        queries.forEach { q -> db.query(q).use { c -> while (c.moveToNext()) c.getString(0)?.let { add(it) } } }
    }

    private fun isUploaded(rel: String, size: Long): Boolean =
        db.query("SELECT size FROM file_sync WHERE rel = ?", arrayOf<Any?>(rel)).use { it.moveToFirst() && it.getLong(0) == size }

    private fun markUploaded(rel: String, size: Long) {
        db.execSQL("INSERT OR REPLACE INTO file_sync (rel, size, uploadedAt) VALUES (?, ?, ?)", arrayOf<Any?>(rel, size, System.currentTimeMillis()))
    }

    private fun upload(api: String, headers: Map<String, String>, rel: String, file: File) {
        val type = contentType(file.name)
        val body = JSONObject().put("key", storageKey(rel)).put("contentType", type)
        val res = Http.request("POST", "$api/files/upload", body.toString(), headers)
        if (!res.ok) throw CloudException("No se pudo pedir permiso para subir ${file.name}", res.code)
        val code = Http.putFile(res.json().getString("url"), file, type)
        if (code !in 200..299) throw CloudException("La subida de ${file.name} falló ($code)", code)
        markUploaded(rel, file.length())
    }

    /** false si el archivo aún no está en la nube (el otro teléfono no lo subió todavía). */
    private fun download(api: String, headers: Map<String, String>, rel: String, target: File): Boolean {
        val body = JSONObject().put("key", storageKey(rel))
        val res = Http.request("POST", "$api/files/download", body.toString(), headers)
        if (!res.ok) throw CloudException("No se pudo pedir permiso para bajar ${target.name}", res.code)
        val code = Http.download(res.json().getString("url"), target)
        if (code == 404 || code == 403) return false
        if (code !in 200..299) throw CloudException("La descarga de ${target.name} falló ($code)", code)
        return true
    }

    companion object {
        /** Ruta relativa a la carpeta privada, o null si el archivo está fuera de ella. */
        fun relativePath(root: File, file: File): String? {
            val base = root.absolutePath.trimEnd('/') + "/"
            val path = file.absolutePath
            return if (path.startsWith(base)) path.removePrefix(base) else null
        }

        /**
         * Lleva una ruta de otro teléfono a la carpeta de este: todo lo que va después de "/files/".
         * Rutas que no son de la app quedan igual.
         */
        fun localize(root: File, path: String): String {
            val i = path.indexOf("/files/")
            return if (i < 0) path else File(root, path.substring(i + "/files/".length)).absolutePath
        }

        /** Clave en el almacenamiento: la ruta relativa con caracteres seguros (la API solo acepta A-Z, 0-9, . _ - /). */
        fun storageKey(rel: String): String = rel.map { if (it.isLetterOrDigit() && it.code < 128 || it in "._-/") it else '_' }.joinToString("")

        fun contentType(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
            "pdf" -> "application/pdf"
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            else -> URLConnection.guessContentTypeFromName(name) ?: "application/octet-stream"
        }
    }
}
