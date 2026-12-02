package com.acrodraw.pdf.ui.components

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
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
            Toast.makeText(context, "Este teléfono no tiene dictado por voz. Usa el micrófono del teclado.", Toast.LENGTH_LONG).show()
        }
    }) {
        Icon(Icons.Outlined.Mic, "Dictar por voz")
    }
}
