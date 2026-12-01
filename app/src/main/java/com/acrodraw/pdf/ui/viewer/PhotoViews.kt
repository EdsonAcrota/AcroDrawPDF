package com.acrodraw.pdf.ui.viewer

import android.graphics.BitmapFactory
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BrokenImage
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.acrodraw.pdf.data.db.PhotoEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Carga una imagen del almacenamiento de la app fuera del hilo principal. */
@Composable
private fun rememberImage(path: String, maxSide: Int = 0): ImageBitmap? {
    val image by produceState<ImageBitmap?>(null, path, maxSide) {
        value = withContext(Dispatchers.IO) {
            val opts = BitmapFactory.Options()
            if (maxSide > 0) {
                val b = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(path, b)
                var sample = 1
                while (maxOf(b.outWidth, b.outHeight) / (sample * 2) >= maxSide) sample *= 2
                opts.inSampleSize = sample
            }
            BitmapFactory.decodeFile(path, opts)?.asImageBitmap()
        }
    }
    return image
}

@Composable
fun PhotoThumb(photo: PhotoEntity, modifier: Modifier = Modifier) {
    val img = rememberImage(photo.thumbnailPath)
    Box(modifier.background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
        if (img != null) Image(img, photo.caption.ifBlank { "Foto" }, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

/** Visor de fotos a pantalla completa: deslizar entre fotos, pellizcar para zoom, leyenda y borrar. */
@Composable
fun PhotoViewer(
    photos: List<PhotoEntity>,
    startIndex: Int,
    onCaption: (PhotoEntity, String) -> Unit,
    onDelete: (PhotoEntity) -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        if (photos.isEmpty()) {
            LaunchedEffect(Unit) { onDismiss() }
        } else PhotoPagerContent(photos, startIndex, onCaption, onDelete, onDismiss)
    }
}

@Composable
private fun PhotoPagerContent(
    photos: List<PhotoEntity>,
    startIndex: Int,
    onCaption: (PhotoEntity, String) -> Unit,
    onDelete: (PhotoEntity) -> Unit,
    onDismiss: () -> Unit,
) {
    run {
        val pager = rememberPagerState(initialPage = startIndex.coerceIn(0, photos.lastIndex)) { photos.size }
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            HorizontalPager(pager, Modifier.fillMaxSize(), key = { photos[it].id }) { i -> ZoomablePhoto(photos[i]) }

            Row(
                Modifier.fillMaxWidth().statusBarsPadding().padding(4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, "Cerrar", tint = Color.White) }
                Text("${pager.currentPage + 1} / ${photos.size}", color = Color.White, style = MaterialTheme.typography.titleSmall)
                IconButton(onClick = { photos.getOrNull(pager.currentPage)?.let(onDelete) }) {
                    Icon(Icons.Outlined.Delete, "Eliminar foto", tint = Color.White)
                }
            }

            photos.getOrNull(pager.currentPage)?.let { photo ->
                var caption by remember(photo.id) { mutableStateOf(photo.caption) }
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black.copy(alpha = 0.55f)).navigationBarsPadding().padding(12.dp)) {
                    OutlinedTextField(
                        value = caption,
                        onValueChange = { caption = it; onCaption(photo, it) },
                        placeholder = { Text("Añadir leyenda", color = Color.White.copy(alpha = 0.6f)) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedBorderColor = Color.White,
                            unfocusedBorderColor = Color.White.copy(alpha = 0.4f),
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ZoomablePhoto(photo: PhotoEntity) {
    val img = rememberImage(photo.filePath, maxSide = 2560)
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val state = rememberTransformableState { zoomChange, panChange, _ ->
        scale = (scale * zoomChange).coerceIn(1f, 6f)
        offset = if (scale == 1f) Offset.Zero else offset + panChange
    }
    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(photo.id) {
                detectTapGestures(onDoubleTap = { if (scale > 1f) { scale = 1f; offset = Offset.Zero } else scale = 2.5f })
            }
            // Solo captura el arrastre con zoom, para que el deslizamiento entre fotos siga funcionando.
            .transformable(state, canPan = { scale > 1f }),
        contentAlignment = Alignment.Center,
    ) {
        when {
            img != null -> Image(
                img, photo.caption.ifBlank { "Foto" },
                Modifier.fillMaxSize().graphicsLayer {
                    scaleX = scale; scaleY = scale
                    translationX = offset.x; translationY = offset.y
                },
                contentScale = ContentScale.Fit,
            )
            else -> CircularProgressIndicator(color = Color.White)
        }
    }
}
