package com.acrodraw.pdf.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import com.acrodraw.pdf.data.db.PersonEntity
import com.acrodraw.pdf.data.db.SpecialtyEntity

/** "Especialidad: Estructuras · Supervisor · Empresa" */
fun PersonEntity.detail(specialties: List<SpecialtyEntity>): String =
    listOfNotNull(
        specialties.firstOrNull { it.id == specialtyId }?.name?.let { "Especialidad: $it" },
        role.takeIf { it.isNotBlank() },
        company.takeIf { it.isNotBlank() },
    ).joinToString(" · ")

/**
 * Campo de persona: se escribe libre o se elige del catálogo del proyecto. Las personas de
 * [preferredSpecialty] (la del plano) aparecen primero. Si lo escrito no está en el catálogo,
 * ofrece agregarlo.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PersonField(
    value: String,
    onValueChange: (String) -> Unit,
    people: List<PersonEntity>,
    specialties: List<SpecialtyEntity>,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String? = null,
    preferredSpecialty: String? = null,
    onAddToCatalog: ((String) -> Unit)? = null,
) {
    var expanded by remember { mutableStateOf(false) }
    // Al abrir la lista se ven todos; solo se filtra mientras se escribe.
    var typing by remember { mutableStateOf(false) }
    val query = value.trim()
    val matches = people
        .filter { it.name.isNotBlank() }
        .filter { !typing || query.isEmpty() || it.name.contains(query, ignoreCase = true) || it.company.contains(query, ignoreCase = true) || it.role.contains(query, ignoreCase = true) }
        .sortedWith(compareBy({ it.specialtyId != preferredSpecialty }, { it.name.lowercase() }))
        .take(30)
    val exact = people.any { it.name.equals(query, ignoreCase = true) }
    val canAdd = onAddToCatalog != null && query.isNotEmpty() && !exact
    ExposedDropdownMenuBox(expanded = expanded && (matches.isNotEmpty() || canAdd), onExpandedChange = { expanded = it; if (it) typing = false }, modifier = modifier) {
        OutlinedTextField(
            value = value,
            onValueChange = { onValueChange(it); typing = true; expanded = true },
            label = label?.let { { Text(it) } },
            placeholder = placeholder?.let { { Text(it) } },
            singleLine = true,
            trailingIcon = if (people.isNotEmpty()) {
                { ExposedDropdownMenuDefaults.TrailingIcon(expanded) }
            } else null,
            supportingText = if (people.isEmpty() && onAddToCatalog != null) {
                { Text("Arma el catálogo de responsables desde el menú del proyecto, o agrégalos aquí al escribir.") }
            } else null,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
            modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryEditable).fillMaxWidth(),
        )
        ExposedDropdownMenu(expanded = expanded && (matches.isNotEmpty() || canAdd), onDismissRequest = { expanded = false }) {
            matches.forEach { p ->
                val detail = p.detail(specialties)
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(p.name)
                            if (detail.isNotBlank()) {
                                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    },
                    onClick = { onValueChange(p.name); expanded = false },
                )
            }
            if (canAdd) {
                DropdownMenuItem(
                    text = { Text("Agregar «$query» al catálogo") },
                    leadingIcon = { Icon(Icons.Outlined.PersonAdd, null) },
                    onClick = { onAddToCatalog?.invoke(query); expanded = false },
                )
            }
        }
    }
}
