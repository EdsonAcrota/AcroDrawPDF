package com.acrodraw.pdf.data.pdf

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import com.acrodraw.pdf.data.db.DocumentDao
import com.acrodraw.pdf.data.db.DocumentEntity
import com.acrodraw.pdf.data.db.PageDao
import com.acrodraw.pdf.data.db.PageEntity
import com.acrodraw.pdf.data.db.ProjectDao
import com.acrodraw.pdf.data.db.newId
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

sealed interface ImportResult {
    data class Imported(val document: DocumentEntity) : ImportResult
    data class AlreadyExists(val document: DocumentEntity) : ImportResult
    data class Failed(val message: String) : ImportResult
}

/** Copia un PDF elegido por el usuario al almacenamiento privado y registra sus páginas. */
@Singleton
class PdfImporter @Inject constructor(
    @ApplicationContext private val context: Context,
    private val documentDao: DocumentDao,
    private val pageDao: PageDao,
    private val projectDao: ProjectDao,
) {
    suspend fun import(projectId: String, uri: Uri): ImportResult = withContext(Dispatchers.IO) {
        val id = newId()
        val target = PdfFiles.pdf(context, id)
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            val input = context.contentResolver.openInputStream(uri) ?: return@withContext ImportResult.Failed("No se pudo abrir el archivo.")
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
            documentDao.findBySha(projectId, sha)?.let {
                target.delete()
                return@withContext ImportResult.AlreadyExists(it)
            }

            val sizes: List<Pair<Int, Int>>
            PdfDocumentRenderer(target).use { renderer ->
                sizes = renderer.pageSizes()
                renderer.renderPage(0, 480)?.let { thumb ->
                    PdfFiles.thumbnail(context, id).outputStream().use { thumb.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    thumb.recycle()
                }
            }
            if (sizes.isEmpty()) {
                target.delete()
                return@withContext ImportResult.Failed("El PDF no tiene páginas.")
            }
            val document = DocumentEntity(
                id = id,
                projectId = projectId,
                name = displayName(uri)?.removeSuffix(".pdf")?.removeSuffix(".PDF") ?: "Plano",
                filePath = target.absolutePath,
                sha256 = sha,
                pageCount = sizes.size,
            )
            documentDao.upsert(document)
            pageDao.upsertAll(sizes.mapIndexed { i, (w, h) -> PageEntity(id, i, w.toFloat(), h.toFloat()) })
            projectDao.touch(projectId)
            ImportResult.Imported(document)
        } catch (e: SecurityException) {
            target.delete()
            ImportResult.Failed("El PDF está protegido con contraseña o no se puede leer.")
        } catch (e: IOException) {
            target.delete()
            ImportResult.Failed("No se pudo leer el PDF: ${e.message ?: "archivo dañado"}.")
        }
    }

    private fun displayName(uri: Uri): String? =
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
}
