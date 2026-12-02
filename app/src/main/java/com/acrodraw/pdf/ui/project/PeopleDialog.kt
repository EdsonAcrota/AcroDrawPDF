package com.acrodraw.pdf.ui.project

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.acrodraw.pdf.data.db.PersonEntity
import com.acrodraw.pdf.data.db.SpecialtyEntity

private val W_NAME = 170.dp
private val W_SPEC = 150.dp
private val W_ROLE = 140.dp
private val W_COMPANY = 150.dp
private val W_PHONE = 120.dp
private val W_EMAIL = 210.dp
private val W_ACTIONS = 96.dp

/**
 * Tabla de responsables a pantalla completa. Cada celda se edita tocándola y se guarda al
 * escribir. Las especialidades son las carpetas de primer nivel del proyecto.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PeopleTable(
    people: List<PersonEntity>,
    specialties: List<SpecialtyEntity>,
    onSave: (PersonEntity) -> Unit,
    onAdd: () -> Unit,
    onDelete: (PersonEntity) -> Unit,
    onMail: (PersonEntity) -> Unit,
    onDismiss: () -> Unit,
) {
    var confirmDelete by remember { mutableStateOf<PersonEntity?>(null) }
    val order = remember { mutableListOf<String>() }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("Responsables") },
                    navigationIcon = { IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, "Cerrar") } },
                )
            },
            floatingActionButton = {
                ExtendedFloatingActionButton(
                    onClick = onAdd,
                    icon = { Icon(Icons.Outlined.PersonAdd, null) },
                    text = { Text("Agregar") },
                )
            },
        ) { padding ->
            Column(Modifier.fillMaxSize().padding(padding)) {
                Text(
                    "Toca una celda para corregirla. Con ✉ se arma un PDF con lo pendiente de esa persona y se abre tu correo.",
                    Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (people.isEmpty()) {
                    Text("Todavía no hay responsables. Toca Agregar.", Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
                }
                Box(Modifier.fillMaxSize().horizontalScroll(rememberScrollState())) {
                    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 96.dp)) {
                        Row(Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(vertical = 10.dp)) {
                            listOf("Nombre" to W_NAME, "Especialidad" to W_SPEC, "Cargo" to W_ROLE, "Empresa" to W_COMPANY, "Teléfono" to W_PHONE, "Correo" to W_EMAIL, "" to W_ACTIONS)
                                .forEach { (h, w) -> Text(h, Modifier.width(w).padding(horizontal = 10.dp), style = MaterialTheme.typography.labelLarge) }
                        }
                        // Orden fijo mientras la tabla está abierta: una fila no salta de lugar al escribir su nombre.
                        people.forEach { p -> if (p.id !in order) order += p.id }
                        val byId = people.associateBy { it.id }
                        order.mapNotNull { byId[it] }.forEach { p ->
                            key(p.id) {
                                PersonRow(p, specialties, onSave, onMail = { onMail(p) }, onDelete = { confirmDelete = p })
                                HorizontalDivider()
                            }
                        }
                    }
                }
            }
        }
    }

    confirmDelete?.let { p ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text(if (p.name.isBlank()) "¿Borrar esta fila?" else "¿Borrar a ${p.name}?") },
            text = { Text("Sale del catálogo. Las observaciones que ya tenía asignadas conservan su nombre.") },
            confirmButton = { TextButton(onClick = { onDelete(p); confirmDelete = null }) { Text("Borrar") } },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancelar") } },
        )
    }
}

@Composable
private fun PersonRow(
    person: PersonEntity,
    specialties: List<SpecialtyEntity>,
    onSave: (PersonEntity) -> Unit,
    onMail: () -> Unit,
    onDelete: () -> Unit,
) {
    // Texto local para que el cursor no salte mientras Room guarda.
    var name by remember(person.id) { mutableStateOf(person.name) }
    var role by remember(person.id) { mutableStateOf(person.role) }
    var company by remember(person.id) { mutableStateOf(person.company) }
    var phone by remember(person.id) { mutableStateOf(person.phone) }
    var email by remember(person.id) { mutableStateOf(person.email) }
    val current by rememberUpdatedState(person)
    fun save(specialtyId: String? = current.specialtyId) = onSave(
        current.copy(name = name.trim(), role = role.trim(), company = company.trim(), phone = phone.trim(), email = email.trim(), specialtyId = specialtyId),
    )
    Row(Modifier.heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        Cell(name, W_NAME, "Nombre", bold = true, caps = KeyboardCapitalization.Words) { name = it; save() }
        SpecialtyCell(specialties.firstOrNull { it.id == person.specialtyId }, specialties) { save(it) }
        Cell(role, W_ROLE, "Cargo", caps = KeyboardCapitalization.Sentences) { role = it; save() }
        Cell(company, W_COMPANY, "Empresa", caps = KeyboardCapitalization.Words) { company = it; save() }
        Cell(phone, W_PHONE, "Teléfono", type = KeyboardType.Phone) { phone = it; save() }
        Cell(email, W_EMAIL, "correo@…", type = KeyboardType.Email) { email = it; save() }
        Row(Modifier.width(W_ACTIONS)) {
            IconButton(onClick = onMail, enabled = name.isNotBlank()) { Icon(Icons.Outlined.Email, "Enviar sus pendientes por correo") }
            IconButton(onClick = onDelete) { Icon(Icons.Outlined.Delete, "Borrar") }
        }
    }
}

@Composable
private fun Cell(
    value: String,
    width: Dp,
    hint: String,
    bold: Boolean = false,
    caps: KeyboardCapitalization = KeyboardCapitalization.None,
    type: KeyboardType = KeyboardType.Text,
    onChange: (String) -> Unit,
) {
    val style = MaterialTheme.typography.bodyMedium.copy(
        color = MaterialTheme.colorScheme.onSurface,
        fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
    )
    BasicTextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        textStyle = style,
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        keyboardOptions = KeyboardOptions(capitalization = caps, keyboardType = type),
        modifier = Modifier.width(width).padding(horizontal = 10.dp, vertical = 14.dp),
        decorationBox = { inner ->
            Box {
                if (value.isEmpty()) Text(hint, style = style.copy(color = MaterialTheme.colorScheme.outline, fontWeight = FontWeight.Normal))
                inner()
            }
        },
    )
}

@Composable
private fun SpecialtyCell(selected: SpecialtyEntity?, specialties: List<SpecialtyEntity>, onPick: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(Modifier.width(W_SPEC)) {
        Row(
            Modifier.fillMaxWidth().clickable { open = true }.padding(horizontal = 10.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            selected?.let { Box(Modifier.size(10.dp).background(Color(it.colorArgb.toInt()), CircleShape)); Spacer(Modifier.width(6.dp)) }
            Text(
                selected?.name ?: "Elegir",
                Modifier.weight(1f),
                maxLines = 1,
                style = MaterialTheme.typography.bodyMedium,
                color = if (selected == null) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface,
            )
            Icon(Icons.Outlined.ArrowDropDown, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("Ninguna") }, onClick = { onPick(null); open = false })
            specialties.forEach { s ->
                DropdownMenuItem(
                    text = { Text(s.name) },
                    leadingIcon = { Box(Modifier.size(10.dp).background(Color(s.colorArgb.toInt()), CircleShape)) },
                    onClick = { onPick(s.id); open = false },
                )
            }
        }
    }
}
