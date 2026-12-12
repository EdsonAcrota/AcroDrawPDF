package com.acrodraw.pdf.ui.project

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import com.acrodraw.pdf.data.export.ExportKind
import java.io.File

@Composable
fun ExportDialog(onDismiss: () -> Unit, onExport: (ExportKind) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Exportar proyecto") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                ExportKind.entries.forEach { kind ->
                    val (icon, detail) = when (kind) {
                        ExportKind.PDF -> Icons.Outlined.PictureAsPdf to "Planos con sus observaciones y mediciones, y una ficha por observación con fotos y campos."
                        ExportKind.RFI -> Icons.Outlined.HelpOutline to "Solo las consultas RFI: registro con número, responsable, fecha límite y estado, más la ficha de cada una con pregunta y respuesta."
                        ExportKind.HTML -> Icons.Outlined.Language to "Página para el navegador con planos, pines, fichas y fotos incluidas. Se puede filtrar por estado."
                        ExportKind.EXCEL -> Icons.Outlined.TableChart to "Una fila por observación con su ubicación y fotos dentro de las celdas, más mediciones y planos."
                        ExportKind.ZIP -> Icons.Outlined.Archive to "Informe PDF y HTML, el Excel y todas las fotos originales en carpetas."
                    }
                    ListItem(
                        headlineContent = { Text(kind.label) },
                        supportingContent = { Text(detail, style = MaterialTheme.typography.bodySmall) },
                        leadingContent = { Icon(icon, null, tint = MaterialTheme.colorScheme.primary) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clickable { onExport(kind) },
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

@Composable
fun ExportProgressDialog(message: String) {
    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        title = { Text("Exportando") },
        text = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(28.dp))
                Spacer(Modifier.width(16.dp))
                Text(message, style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = {},
    )
}

/** Abre el menú del sistema para enviar o guardar el archivo exportado. */
fun shareExport(context: Context, file: File, kind: ExportKind) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    val mime = when (kind) {
        ExportKind.PDF, ExportKind.RFI -> "application/pdf"
        ExportKind.HTML -> "text/html"
        ExportKind.EXCEL -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        ExportKind.ZIP -> "application/zip"
    }
    val send = Intent(Intent.ACTION_SEND)
        .setType(mime)
        .putExtra(Intent.EXTRA_STREAM, uri)
        .putExtra(Intent.EXTRA_SUBJECT, file.nameWithoutExtension)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(send, "Compartir ${kind.label.lowercase()}"))
}

/**
 * Abre el correo (Gmail u otro) con el PDF adjunto, el destinatario, el asunto y el texto
 * listos. La persona revisa y envía desde su propia cuenta.
 */
fun sendMail(context: Context, file: File, to: String, subject: String, body: String) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    val send = Intent(Intent.ACTION_SEND)
        .setType("application/pdf")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .putExtra(Intent.EXTRA_SUBJECT, subject)
        .putExtra(Intent.EXTRA_TEXT, body)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    val emails = to.split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }
    if (emails.isNotEmpty()) send.putExtra(Intent.EXTRA_EMAIL, emails.toTypedArray())
    context.startActivity(Intent.createChooser(send, "Enviar por correo"))
}
