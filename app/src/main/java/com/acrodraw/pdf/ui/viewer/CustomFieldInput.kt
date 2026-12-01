package com.acrodraw.pdf.ui.viewer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.acrodraw.pdf.data.db.CustomFieldEntity
import com.acrodraw.pdf.data.db.FieldType
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private val DISPLAY_DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy")

/** Entrada de un campo adicional según su tipo. Las fechas se guardan como AAAA-MM-DD. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CustomFieldInput(pinId: String, field: CustomFieldEntity, value: String, onChange: (String) -> Unit) {
    when (field.type) {
        FieldType.TEXT, FieldType.NUMBER -> {
            var text by remember(pinId, field.id) { mutableStateOf(value) }
            OutlinedTextField(
                value = text,
                onValueChange = { new ->
                    val ok = field.type == FieldType.TEXT || new.isEmpty() || new.replace(',', '.').toDoubleOrNull() != null || new == "-"
                    if (ok) { text = new; onChange(new) }
                },
                label = { Text(field.name) },
                singleLine = field.type == FieldType.NUMBER,
                keyboardOptions = if (field.type == FieldType.NUMBER) KeyboardOptions(keyboardType = KeyboardType.Decimal)
                else KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        FieldType.BOOLEAN -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(field.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Switch(checked = value == "true", onCheckedChange = { onChange(if (it) "true" else "") })
        }
        FieldType.CHOICE -> Column {
            Text(field.name, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                field.options.split('\n').map { it.trim() }.filter { it.isNotEmpty() }.forEach { option ->
                    FilterChip(
                        selected = value == option,
                        onClick = { onChange(if (value == option) "" else option) },
                        label = { Text(option) },
                    )
                }
            }
        }
        FieldType.DATE -> {
            var picking by remember { mutableStateOf(false) }
            val date = runCatching { LocalDate.parse(value) }.getOrNull()
            OutlinedTextField(
                value = date?.format(DISPLAY_DATE).orEmpty(),
                onValueChange = {},
                readOnly = true,
                label = { Text(field.name) },
                trailingIcon = {
                    Row {
                        if (date != null) IconButton(onClick = { onChange("") }) { Icon(Icons.Outlined.Clear, "Borrar fecha") }
                        IconButton(onClick = { picking = true }) { Icon(Icons.Outlined.CalendarMonth, "Elegir fecha") }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            if (picking) {
                val state = rememberDatePickerState(
                    initialSelectedDateMillis = (date ?: LocalDate.now()).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
                )
                DatePickerDialog(
                    onDismissRequest = { picking = false },
                    confirmButton = {
                        TextButton(onClick = {
                            state.selectedDateMillis?.let {
                                onChange(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toString())
                            }
                            picking = false
                        }) { Text("Aceptar") }
                    },
                    dismissButton = { TextButton(onClick = { picking = false }) { Text("Cancelar") } },
                ) { DatePicker(state) }
            }
        }
    }
}
