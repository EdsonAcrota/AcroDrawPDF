package com.acrodraw.pdf.ui.components

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import com.acrodraw.pdf.data.db.PinStatus
import com.acrodraw.pdf.data.pdf.PdfFiles
import com.acrodraw.pdf.ui.theme.StatusColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Marcador numerado con el color del estado. Mantiene su tamaño en pantalla con cualquier zoom. */
@Composable
fun PinMarker(number: Int, status: PinStatus, selected: Boolean, modifier: Modifier = Modifier, size: Dp = 30.dp, rfi: Boolean = false) {
    val color = StatusColors.of(status)
    // Los RFI se distinguen con una marca cuadrada.
    val shape = if (rfi) RoundedCornerShape(28) else CircleShape
    Box(
        modifier
            .size(if (selected) size + 6.dp else size)
            .shadow(if (selected) 8.dp else 3.dp, shape)
            .background(Color.White, shape)
            .padding(2.5.dp)
            .background(color, shape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            number.toString(),
            color = Color.White,
            fontWeight = FontWeight.Bold,
            fontSize = if (number > 99) 10.sp else 13.sp,
        )
    }
}

/** Fila con un punto de color y el conteo de pines por estado. */
@Composable
fun StatusCounts(counts: Map<PinStatus, Int>, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        PinStatus.entries.filter { it != PinStatus.DISMISSED }.forEach { status ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).background(StatusColors.of(status), CircleShape))
                Spacer(Modifier.width(4.dp))
                Text("${counts[status] ?: 0}", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

/** Miniatura guardada al importar el PDF. Muestra un icono mientras carga o si no existe. */
@Composable
fun DocumentThumbnail(documentId: String?, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val image by produceState<ImageBitmap?>(null, documentId) {
        value = documentId?.let { id ->
            withContext(Dispatchers.IO) {
                val file = PdfFiles.thumbnail(context, id)
                if (file.exists()) BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap() else null
            }
        }
    }
    Box(modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
        val img = image
        if (img != null) {
            Image(img, null, Modifier.fillMaxSize().background(Color.White), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
        } else {
            Icon(Icons.Outlined.Description, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.outline)
        }
    }
}

/** Estado vacío con icono, título e instrucción. */
@Composable
fun EmptyState(icon: ImageVector, title: String, message: String, modifier: Modifier = Modifier) {
    Column(modifier.padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(96.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, Modifier.size(44.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
        }
        Spacer(Modifier.height(20.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(
            message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
