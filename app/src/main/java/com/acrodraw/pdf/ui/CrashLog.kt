package com.acrodraw.pdf.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.io.File

object CrashLog {
    fun file(context: Context) = File(context.filesDir, "ultimo_cierre.txt")
}

/** Si la app se cerró la vez anterior, muestra el detalle para enviarlo. */
@Composable
fun CrashReportDialog() {
    val context = LocalContext.current
    var text by remember { mutableStateOf(CrashLog.file(context).takeIf { it.exists() }?.readText()) }
    val report = text ?: return
    fun dismiss() { CrashLog.file(context).delete(); text = null }
    AlertDialog(
        onDismissRequest = ::dismiss,
        title = { Text("La app se cerró inesperadamente") },
        text = {
            Text(
                "Envía este detalle para corregirlo:\n\n$report",
                Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                style = MaterialTheme.typography.bodySmall,
            )
        },
        confirmButton = {
            TextButton(onClick = {
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, report)
                context.startActivity(Intent.createChooser(send, "Enviar detalle del error"))
                dismiss()
            }) { Text("Compartir") }
        },
        dismissButton = {
            TextButton(onClick = {
                val clipboard = context.getSystemService(ClipboardManager::class.java)
                clipboard.setPrimaryClip(ClipData.newPlainText("Error AcroDrawPDF", report))
                dismiss()
            }) { Text("Copiar") }
        },
    )
}
