package com.acrodraw.pdf.ui

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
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

    /**
     * Cierres que no pasan por Java (por ejemplo, del motor de PDF del sistema): Android 11+
     * guarda el motivo de salida del proceso. Devuelve el más reciente aún no mostrado.
     */
    fun lastNativeExit(context: Context): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val am = context.getSystemService(ActivityManager::class.java) ?: return null
        val info = runCatching { am.getHistoricalProcessExitReasons(context.packageName, 0, 1).firstOrNull() }.getOrNull() ?: return null
        val prefs = context.getSharedPreferences("diagnostico", Context.MODE_PRIVATE)
        if (info.timestamp <= prefs.getLong("ultimo_visto", 0L)) return null
        prefs.edit().putLong("ultimo_visto", info.timestamp).apply()
        val reason = when (info.reason) {
            ApplicationExitInfo.REASON_CRASH_NATIVE -> "cierre nativo"
            ApplicationExitInfo.REASON_LOW_MEMORY -> "memoria baja del sistema"
            ApplicationExitInfo.REASON_ANR -> "app sin responder"
            ApplicationExitInfo.REASON_SIGNALED -> "señal ${info.status}"
            else -> return null
        }
        return "AcroDrawPDF · ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE}\n\n" +
            "Motivo: $reason\n${info.description.orEmpty()}\nMemoria (PSS): ${info.pss / 1024} MB"
    }
}

/** Si la app se cerró la vez anterior, muestra el detalle para enviarlo. */
@Composable
fun CrashReportDialog() {
    val context = LocalContext.current
    var text by remember { mutableStateOf(CrashLog.file(context).takeIf { it.exists() }?.readText() ?: CrashLog.lastNativeExit(context)) }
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
