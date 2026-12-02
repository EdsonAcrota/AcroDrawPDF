package com.acrodraw.pdf.ui.project

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.acrodraw.pdf.data.db.PersonEntity
import com.acrodraw.pdf.data.db.SpecialtyEntity

/**
 * Catálogo de responsables del proyecto, agrupado por especialidad. Las especialidades son
 * las carpetas de primer nivel del proyecto.
 */
@Composable
fun PeopleDialog(
    people: List<PersonEntity>,
    specialties: List<SpecialtyEntity>,
    onSave: (PersonEntity) -> Unit,
    onNew: (name: String, company: String, role: String, specialtyId: String?, email: String, phone: String) -> Unit,
    onDelete: (PersonEntity) -> Unit,
    onDismiss: () -> Unit,
) {
    var editing by remember { mutableStateOf<PersonEntity?>(null) }
    var creating by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<PersonEntity?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Responsables") },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                Text(
                    "Personas a quienes se asignan observaciones y que responden consultas. Se eligen desde la ficha de cada pin.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                if (people.isEmpty()) {
                    Text("Todavía no hay responsables.", Modifier.padding(vertical = 12.dp), style = MaterialTheme.typography.bodyMedium)
                }
                val groups = people.groupBy { p -> specialties.firstOrNull { it.id == p.specialtyId } }
                    .toList()
                    .sortedWith(compareBy({ it.first == null }, { it.first?.sortOrder ?: 0 }))
                groups.forEach { (spec, list) ->
                    Row(Modifier.padding(top = 10.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(10.dp).background(spec?.let { Color(it.colorArgb.toInt()) } ?: MaterialTheme.colorScheme.outline, CircleShape))
                        Spacer(Modifier.width(8.dp))
                        Text(spec?.name ?: "Sin especialidad", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    }
                    list.forEach { p ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(p.name, style = MaterialTheme.typography.bodyLarge)
                                val detail = listOf(p.role, p.company, p.phone, p.email).filter { it.isNotBlank() }.joinToString(" · ")
                                if (detail.isNotBlank()) Text(detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            IconButton(onClick = { editing = p }) { Icon(Icons.Outlined.Edit, "Editar") }
                            IconButton(onClick = { confirmDelete = p }) { Icon(Icons.Outlined.Delete, "Borrar") }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Listo") } },
        dismissButton = {
            TextButton(onClick = { creating = true }) {
                Icon(Icons.Outlined.PersonAdd, null)
                Spacer(Modifier.width(6.dp))
                Text("Agregar")
            }
        },
    )

    if (creating || editing != null) {
        PersonEditor(
            person = editing,
            specialties = specialties,
            onDismiss = { creating = false; editing = null },
            onSave = { name, company, role, specialtyId, email, phone ->
                val e = editing
                if (e != null) onSave(e.copy(name = name, company = company, role = role, specialtyId = specialtyId, email = email, phone = phone))
                else onNew(name, company, role, specialtyId, email, phone)
                creating = false
                editing = null
            },
        )
    }

    confirmDelete?.let { p ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("¿Borrar a ${p.name}?") },
            text = { Text("Sale del catálogo. Las observaciones que ya tenía asignadas conservan su nombre.") },
            confirmButton = { TextButton(onClick = { onDelete(p); confirmDelete = null }) { Text("Borrar") } },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancelar") } },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PersonEditor(
    person: PersonEntity?,
    specialties: List<SpecialtyEntity>,
    onDismiss: () -> Unit,
    onSave: (name: String, company: String, role: String, specialtyId: String?, email: String, phone: String) -> Unit,
) {
    var name by remember { mutableStateOf(person?.name.orEmpty()) }
    var company by remember { mutableStateOf(person?.company.orEmpty()) }
    var role by remember { mutableStateOf(person?.role.orEmpty()) }
    var specialtyId by remember { mutableStateOf(person?.specialtyId) }
    var email by remember { mutableStateOf(person?.email.orEmpty()) }
    var phone by remember { mutableStateOf(person?.phone.orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (person == null) "Nuevo responsable" else "Editar responsable") },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    name, { name = it }, label = { Text("Nombre") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words), modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    role, { role = it }, label = { Text("Cargo o rol") }, placeholder = { Text("Proyectista, supervisor, residente…") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences), modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    company, { company = it }, label = { Text("Empresa") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words), modifier = Modifier.fillMaxWidth(),
                )
                Text("Especialidad", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = specialtyId == null, onClick = { specialtyId = null }, label = { Text("Ninguna") })
                    specialties.forEach { s ->
                        FilterChip(selected = specialtyId == s.id, onClick = { specialtyId = s.id }, label = { Text(s.name) })
                    }
                }
                OutlinedTextField(
                    phone, { phone = it }, label = { Text("Teléfono") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    email, { email = it }, label = { Text("Correo") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(name.trim(), company.trim(), role.trim(), specialtyId, email.trim(), phone.trim()) },
                enabled = name.isNotBlank(),
            ) { Text("Guardar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}
