package com.acrodraw.pdf.data.pdf

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import androidx.room.withTransaction
import com.acrodraw.pdf.data.db.AcroDrawDatabase
import com.acrodraw.pdf.data.db.DocumentEntity
import com.acrodraw.pdf.data.db.PageEntity
import com.acrodraw.pdf.data.db.newId
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

/** PDF ya copiado y leído, esperando que el usuario confirme especialidad y si separa las hojas. */
data class PreparedImport(
    val file: File,
    val sha256: String,
    val name: String,
    /** Tamaño de cada página en puntos PDF. */
    val pageSizes: List<Pair<Int, Int>>,
    /** Si ese PDF ya estaba en el proyecto, el plano existente. */
    val duplicateOf: DocumentEntity?,
) {
    val pageCount get() = pageSizes.size
}

sealed interface PrepareResult {
    data class Ready(val import: PreparedImport) : PrepareResult
    data class Failed(val message: String) : PrepareResult
}

/** Copia un PDF elegido por el usuario al almacenamiento privado y registra sus planos y páginas. */
@Singleton
class PdfImporter @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: AcroDrawDatabase,
) {
    /** Paso 1: copia el archivo, calcula su huella y lee las páginas. */
    suspend fun prepare(projectId: String, uri: Uri): PrepareResult = withContext(Dispatchers.IO) {
        val fileId = newId()
        val target = PdfFiles.pdf(context, fileId)
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            val input = context.contentResolver.openInputStream(uri)
                ?: return@withContext PrepareResult.Failed("No se pudo abrir el archivo.")
            input.use { inp ->
                target.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = inp.read(buffer)
                        if (read < 0) break
                        digest.update(buffer, 0, read)
                        out.write(buffer, 0, read)
                    }
                }
            }
            val sha = digest.digest().joinToString("") { "%02x".format(it) }
            val sizes = PdfDocumentRenderer(target).use { it.pageSizes() }
            if (sizes.isEmpty()) {
                target.delete()
                return@withContext PrepareResult.Failed("El PDF no tiene páginas.")
            }
            val name = displayName(uri)?.replace(Regex("\\.pdf$", RegexOption.IGNORE_CASE), "") ?: "Plano"
            PrepareResult.Ready(PreparedImport(target, sha, name, sizes, db.documentDao().findBySha(projectId, sha)))
        } catch (e: SecurityException) {
            target.delete()
            PrepareResult.Failed("El PDF está protegido con contraseña o no se puede leer.")
        } catch (e: IOException) {
            target.delete()
            PrepareResult.Failed("No se pudo leer el PDF: ${e.message ?: "archivo dañado"}.")
        }
    }

    /**
     * Paso 2: crea los planos. Con [splitSheets], cada hoja es un plano propio que comparte el
     * mismo archivo (sin copiar ni rasterizar), llamado "<nombre> - Hoja N".
     * Devuelve los ids de los planos creados.
     */
    suspend fun commit(projectId: String, prepared: PreparedImport, specialtyId: String?, splitSheets: Boolean): List<String> =
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val documents = if (splitSheets && prepared.pageCount > 1) {
                prepared.pageSizes.indices.map { i ->
                    DocumentEntity(
                        projectId = projectId,
                        name = "${prepared.name} - Hoja ${i + 1}",
                        filePath = prepared.file.absolutePath,
                        sha256 = prepared.sha256,
                        pageCount = 1,
                        firstPage = i,
                        specialtyId = specialtyId,
                        importedAt = now + i, // conserva el orden de las hojas
                    )
                }
            } else {
                listOf(
                    DocumentEntity(
                        projectId = projectId,
                        name = prepared.name,
                        filePath = prepared.file.absolutePath,
                        sha256 = prepared.sha256,
                        pageCount = prepared.pageCount,
                        specialtyId = specialtyId,
                        importedAt = now,
                    ),
                )
            }
            val pages = documents.flatMap { doc ->
                (0 until doc.pageCount).map { i ->
                    val (w, h) = prepared.pageSizes[doc.firstPage + i]
                    PageEntity(doc.id, i, w.toFloat(), h.toFloat())
                }
            }
            db.withTransaction {
                db.documentDao().upsertAll(documents)
                db.pageDao().upsertAll(pages)
                db.projectDao().touch(projectId)
            }
            // Miniaturas: la primera hoja de cada plano.
            PdfDocumentRenderer(prepared.file).use { renderer ->
                documents.forEach { doc ->
                    renderer.renderPage(doc.firstPage, 480)?.let { thumb ->
                        PdfFiles.thumbnail(context, doc.id).outputStream().use { thumb.compress(Bitmap.CompressFormat.PNG, 100, it) }
                        thumb.recycle()
                    }
                }
            }
            documents.map { it.id }
        }

    /** El usuario canceló: borra la copia temporal. */
    fun discard(prepared: PreparedImport) {
        prepared.file.delete()
    }

    private fun displayName(uri: Uri): String? =
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
}
