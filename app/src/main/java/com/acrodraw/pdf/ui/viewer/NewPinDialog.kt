package com.acrodraw.pdf.ui.viewer

import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.ReportProblem
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.Color

/** Al crear un pin se elige primero qué es: observación (se subsana) o RFI (se responde). */
@Composable
fun NewPinDialog(onDismiss: () -> Unit, onPick: (rfi: Boolean) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("¿Qué vas a registrar?") },
        text = {
            Column {
                ListItem(
                    headlineContent = { Text("Observación") },
                    supportingContent = { Text("Algo que el responsable debe corregir o subsanar") },
                    leadingContent = { Icon(Icons.Outlined.ReportProblem, null, tint = AskColor) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable { onPick(false) },
                )
                ListItem(
                    headlineContent = { Text("RFI (consulta)") },
                    supportingContent = { Text("Una pregunta al proyectista que espera respuesta") },
                    leadingContent = { Icon(Icons.Outlined.HelpOutline, null) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable { onPick(true) },
                )
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}
