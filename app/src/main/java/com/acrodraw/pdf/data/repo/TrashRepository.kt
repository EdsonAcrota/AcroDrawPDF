package com.acrodraw.pdf.data.repo

import android.content.Context
import androidx.room.withTransaction
import com.acrodraw.pdf.data.db.AcroDrawDatabase
import com.acrodraw.pdf.data.db.TrashDao
import com.acrodraw.pdf.data.pdf.PdfFiles
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Papelera. Borrar algo solo lo oculta (borrado lógico); pasados [KEEP_DAYS] días
 * las filas y sus archivos se eliminan de verdad para no llenar el teléfono.
 */
@Singleton
class TrashRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: AcroDrawDatabase,
    private val trash: TrashDao,
    private val attachmentFiles: AttachmentRepository,
) {
    suspend fun purgeOld(now: Long = System.currentTimeMillis()) = withContext(Dispatchers.IO) {
        val cutoff = now - TimeUnit.DAYS.toMillis(KEEP_DAYS)
        val docIds = trash.documentIds(cutoff)
        val docFiles = trash.documentFiles(cutoff)
        val photos = trash.photos(cutoff)
        val attachments = trash.attachments(cutoff)
        db.withTransaction {
            trash.purgeProjects(cutoff)
            trash.purgeDocuments(cutoff)
            trash.purgePins(cutoff)
            trash.purgeEvents(cutoff)
            trash.purgeFields(cutoff)
            trash.purgeSpecialties(cutoff)
            trash.purgeCategories(cutoff)
            trash.purgePeople(cutoff)
            trash.purgePages(cutoff)
            trash.purgePhotos(cutoff)
            trash.purgeValues(cutoff)
            trash.purgeScales(cutoff)
            trash.purgeMeasurements(cutoff)
            trash.purgeAnnotations(cutoff)
            trash.purgeAttachments(cutoff)
        }
        // Archivos: solo después de borrar las filas, y el PDF solo si ningún otro plano lo comparte.
        docIds.forEach { PdfFiles.thumbnail(context, it).delete() }
        docFiles.distinct().forEach { if (trash.documentsUsing(it) == 0) File(it).delete() }
        photos.forEach { File(it.filePath).delete(); File(it.thumbnailPath).delete() }
        attachmentFiles.deleteFiles(attachments)
    }

    companion object {
        const val KEEP_DAYS = 30L
    }
}
