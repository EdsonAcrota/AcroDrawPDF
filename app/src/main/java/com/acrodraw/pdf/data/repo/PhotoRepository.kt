package com.acrodraw.pdf.data.repo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import com.acrodraw.pdf.data.db.PhotoDao
import com.acrodraw.pdf.data.db.PhotoEntity
import com.acrodraw.pdf.data.db.newId
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max
import kotlin.math.roundToInt

private const val MAX_SIDE = 2560
private const val THUMB_SIDE = 320

/** Fotos de las observaciones: se copian y comprimen dentro de la app. */
@Singleton
class PhotoRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val photoDao: PhotoDao,
) {
    private fun dir(name: String) = File(context.filesDir, name).apply { mkdirs() }

    /** Archivo temporal y su Uri para que la cámara del sistema guarde la foto. */
    fun newCameraTarget(): Pair<File, Uri> {
        val file = File(File(context.cacheDir, "camera").apply { mkdirs() }, "${newId()}.jpg")
        return file to FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    }

    /** Imagen copiada dentro de la app: archivo, miniatura y tamaño. */
    class ImportedImage(val file: File, val thumb: File, val width: Int, val height: Int)

    /** Copia, endereza según EXIF y reduce a 2560 px la imagen, con su miniatura, dentro de [folder]. */
    suspend fun importImage(source: Uri, folder: String): ImportedImage? = withContext(Dispatchers.IO) {
        runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(source)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0) return@runCatching null
            var sample = 1
            while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_SIDE) sample *= 2
            val decoded = context.contentResolver.openInputStream(source)?.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
            } ?: return@runCatching null

            val rotation = context.contentResolver.openInputStream(source)?.use {
                when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            } ?: 0f
            val full = scaleAndRotate(decoded, MAX_SIDE, rotation)
            val ts = minOf(1f, THUMB_SIDE.toFloat() / max(full.width, full.height))
            val thumb = Bitmap.createScaledBitmap(full, (full.width * ts).roundToInt().coerceAtLeast(1), (full.height * ts).roundToInt().coerceAtLeast(1), true)

            val id = newId()
            val photoFile = File(dir(folder), "$id.jpg")
            val thumbFile = File(dir("$folder/thumbs"), "$id.jpg")
            photoFile.outputStream().use { full.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            thumbFile.outputStream().use { thumb.compress(Bitmap.CompressFormat.JPEG, 80, it) }
            val result = ImportedImage(photoFile, thumbFile, full.width, full.height)
            if (thumb !== full) thumb.recycle()
            full.recycle()
            result
        }.getOrNull()
    }

    /** Copia la foto a la observación. */
    suspend fun add(pinId: String, source: Uri): Boolean {
        val img = importImage(source, "photos") ?: return false
        photoDao.upsert(
            PhotoEntity(
                id = img.file.nameWithoutExtension,
                pinId = pinId,
                filePath = img.file.absolutePath,
                thumbnailPath = img.thumb.absolutePath,
                width = img.width,
                height = img.height,
                sortOrder = photoDao.nextOrder(pinId),
            ),
        )
        return true
    }

    suspend fun updateCaption(photo: PhotoEntity, caption: String) = photoDao.upsert(photo.copy(caption = caption))

    suspend fun delete(photo: PhotoEntity) = withContext(Dispatchers.IO) {
        photoDao.delete(photo)
        File(photo.filePath).delete()
        File(photo.thumbnailPath).delete()
    }

    private fun scaleAndRotate(src: Bitmap, maxSide: Int, rotation: Float): Bitmap {
        val scale = minOf(1f, maxSide.toFloat() / max(src.width, src.height))
        if (scale == 1f && rotation == 0f) return src
        val m = Matrix().apply {
            postScale(scale, scale)
            postRotate(rotation)
        }
        val out = Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
        if (out !== src) src.recycle()
        return out
    }
}
