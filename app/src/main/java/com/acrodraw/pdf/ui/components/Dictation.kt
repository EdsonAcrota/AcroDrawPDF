package com.acrodraw.pdf.ui.components

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

/** Junta lo dictado al texto que ya había, con un espacio entre medio. */
fun appendDictation(current: String, spoken: String): String {
    val add = spoken.trim().replaceFirstChar { if (current.isBlank() || current.trimEnd().endsWith('.')) it.uppercaseChar() else it }
    if (add.isEmpty()) return current
    return if (current.isBlank()) add else current.trimEnd() + " " + add
}

/**
 * Botón de micrófono: abre el dictado de Google del teléfono en español. Funciona sin
 * internet si el teléfono tiene descargado el paquete de voz en español.
 */
@Composable
fun DictationButton(onText: (String) -> Unit) {
    val context = LocalContext.current
    var missing by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) {
            r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let(onText)
        }
    }
    IconButton(onClick = {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-PE")
            .putExtra(RecognizerIntent.EXTRA_PROMPT, "Habla ahora")
            .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        try {
            launcher.launch(intent)
        } catch (e: ActivityNotFoundException) {
            missing = true
        }
    }) {
        Icon(Icons.Outlined.Mic, "Dictar por voz")
    }
    if (missing) {
        AlertDialog(
            onDismissRequest = { missing = false },
            title = { Text("Falta el dictado por voz") },
            text = {
                Text(
                    "Este teléfono no tiene instalado el reconocimiento de voz. Se instala gratis con la app de Google " +
                        "desde Play Store. Después, para dictar sin internet, descarga el español en: Google › Ajustes › Voz › Reconocimiento sin conexión.",
                )
            },
            confirmButton = {
                TextButton(onClick = { missing = false; openStore(context, GOOGLE_APP) }) { Text("Instalar") }
            },
            dismissButton = { TextButton(onClick = { missing = false }) { Text("Ahora no") } },
        )
    }
}

/** App de Google: trae el servicio de reconocimiento de voz que usa el dictado. */
private const val GOOGLE_APP = "com.google.android.googlequicksearchbox"

private fun openStore(context: Context, pkg: String) {
    val market = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(market)
    } catch (e: ActivityNotFoundException) {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$pkg")))
        }.onFailure { Toast.makeText(context, "No se pudo abrir Play Store.", Toast.LENGTH_LONG).show() }
    }
}
