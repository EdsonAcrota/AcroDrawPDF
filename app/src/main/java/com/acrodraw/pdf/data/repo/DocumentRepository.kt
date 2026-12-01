package com.acrodraw.pdf.data.repo

import android.content.Context
import com.acrodraw.pdf.data.db.DocumentDao
import com.acrodraw.pdf.data.db.DocumentEntity
import com.acrodraw.pdf.data.pdf.PdfFiles
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** Operaciones sobre planos que tocan base de datos y archivos a la vez. */
@Singleton
class DocumentRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val documentDao: DocumentDao,
) {
    suspend fun rename(id: String, name: String) = documentDao.rename(id, name.trim())

    suspend fun setSpecialty(id: String, specialtyId: String?) = documentDao.setSpecialty(id, specialtyId)

    /** Borra el plano, sus pines (en cascada) y su miniatura; el PDF solo si ningún otro plano lo usa. */
    suspend fun delete(document: DocumentEntity) = withContext(Dispatchers.IO) {
        documentDao.delete(document)
        PdfFiles.thumbnail(context, document.id).delete()
        if (documentDao.countUsingFile(document.filePath) == 0) File(document.filePath).delete()
    }
}
