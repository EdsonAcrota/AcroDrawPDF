package com.acrodraw.pdf.data.repo

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.acrodraw.pdf.data.db.AttachmentDao
import com.acrodraw.pdf.data.db.AttachmentEntity
import com.acrodraw.pdf.data.db.newId
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** Foto o archivo elegido en el diálogo de subsanación, antes de guardarlo. */
data class PendingAttachment(val uri: Uri, val isPhoto: Boolean, val name: String, val cleanup: File? = null)

/** Adjuntos de subsanaciones y comentarios: fotos (reducidas, con miniatura) y archivos tal cual. */
@Singleton
class AttachmentRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: AttachmentDao,
    private val photos: PhotoRepository,
) {
    private val dir get() = File(context.filesDir, "attachments").apply { mkdirs() }

    /** Nombre visible de un archivo elegido con el selector del sistema. */
    fun displayName(uri: Uri): String = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "archivo"

    /** Guarda los adjuntos del evento; devuelve cuántos no se pudieron guardar. */
    suspend fun addAll(eventId: String, pinId: String, items: List<PendingAttachment>): Int {
        var failed = 0
        items.forEach { item ->
            val ok = if (item.isPhoto) addPhoto(eventId, pinId, item) else addFile(eventId, pinId, item)
            item.cleanup?.delete()
            if (!ok) failed++
        }
        return failed
    }

    private suspend fun addPhoto(eventId: String, pinId: String, item: PendingAttachment): Boolean {
        val img = photos.importImage(item.uri, "attachments/photos") ?: return false
        dao.upsert(
            AttachmentEntity(
                eventId = eventId, pinId = pinId, isPhoto = true,
                name = item.name.ifBlank { img.file.name }, mime = "image/jpeg",
                filePath = img.file.absolutePath, thumbnailPath = img.thumb.absolutePath,
                width = img.width, height = img.height, sizeBytes = img.file.length(),
            ),
        )
        return true
    }

    private suspend fun addFile(eventId: String, pinId: String, item: PendingAttachment): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val name = item.name.ifBlank { displayName(item.uri) }
            val safe = name.replace(Regex("""[\\/:*?"<>|]+"""), "_").take(80)
            val target = File(File(dir, newId()).apply { mkdirs() }, safe)
            val input = context.contentResolver.openInputStream(item.uri) ?: return@runCatching false
            input.use { inp -> target.outputStream().use { inp.copyTo(it) } }
            val mime = context.contentResolver.getType(item.uri) ?: "application/octet-stream"
            dao.upsert(
                AttachmentEntity(
                    eventId = eventId, pinId = pinId, isPhoto = false, name = name, mime = mime,
                    filePath = target.absolutePath, sizeBytes = target.length(),
                ),
            )
            true
        }.getOrDefault(false)
    }

    /** Borra los archivos en disco; lo usa la papelera al eliminar definitivamente. */
    fun deleteFiles(list: List<AttachmentEntity>) {
        list.forEach { a ->
            val f = File(a.filePath)
            f.delete()
            a.thumbnailPath?.let { File(it).delete() }
            // Los archivos van en una carpeta propia: se borra si quedó vacía.
            if (!a.isPhoto) f.parentFile?.takeIf { it.listFiles().isNullOrEmpty() }?.delete()
        }
    }
}
