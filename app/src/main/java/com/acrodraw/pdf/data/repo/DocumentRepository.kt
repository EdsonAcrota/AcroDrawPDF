package com.acrodraw.pdf.data.repo

import com.acrodraw.pdf.data.db.DocumentDao
import com.acrodraw.pdf.data.db.DocumentEntity
import javax.inject.Inject
import javax.inject.Singleton

/** Operaciones sobre planos. */
@Singleton
class DocumentRepository @Inject constructor(
    private val documentDao: DocumentDao,
) {
    suspend fun rename(id: String, name: String) = documentDao.rename(id, name.trim())

    suspend fun setSpecialty(id: String, specialtyId: String?) = documentDao.setSpecialty(id, specialtyId)

    /**
     * Manda el plano a la papelera (borrado lógico) junto con sus pines, fotos y mediciones.
     * El PDF y la miniatura se conservan para poder restaurarlo; se eliminan al vaciar la papelera.
     */
    suspend fun delete(document: DocumentEntity) = documentDao.delete(document.id)

    suspend fun restore(id: String) = documentDao.restore(id)
}
