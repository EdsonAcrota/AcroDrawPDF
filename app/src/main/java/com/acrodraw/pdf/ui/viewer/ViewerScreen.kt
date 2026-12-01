package com.acrodraw.pdf.ui.viewer

import androidx.compose.animation.core.animate
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.outlined.AddLocationAlt
import androidx.compose.material.icons.outlined.CenterFocusStrong
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.SquareFoot
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.acrodraw.pdf.data.db.PinStatus
import com.acrodraw.pdf.ui.components.PinMarker
import com.acrodraw.pdf.ui.components.SamplePlanCanvas
import com.acrodraw.pdf.ui.sample.SampleData
import com.acrodraw.pdf.ui.sample.SamplePin
import com.acrodraw.pdf.ui.theme.label
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private const val PAGE_ASPECT = 1.414f // A-series horizontal
private const val MIN_ZOOM = 1f
private const val MAX_ZOOM = 12f

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ViewerScreen(documentId: String, twoPane: Boolean, onBack: () -> Unit) {
    val document = remember(documentId) { SampleData.document(documentId) }
    val pins = remember(documentId) { mutableStateListOf<SamplePin>().apply { addAll(document.pins) } }
    var page by remember { mutableStateOf(0) }
    var selectedId by remember { mutableStateOf<String?>(null) }
    var showList by remember { mutableStateOf(false) }
    var statusFilter by remember { mutableStateOf<PinStatus?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current

    // Estado de zoom y desplazamiento de la página.
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }

    /** Anima zoom y desplazamiento a la vez. */
    suspend fun animateView(targetZoom: Float, targetPan: Offset) {
        val startZoom = zoom
        val startPan = pan
        animate(0f, 1f) { t, _ ->
            zoom = startZoom + (targetZoom - startZoom) * t
            pan = startPan + (targetPan - startPan) * t
        }
    }

    val pagePins = pins.filter { it.page == page && (statusFilter == null || it.status == statusFilter) }
    val selected = pins.firstOrNull { it.id == selectedId }

    fun addPinAt(x: Float, y: Float) {
        val pin = SamplePin(
            id = "new-${pins.size + 1}",
            number = (pins.maxOfOrNull { it.number } ?: 0) + 1,
            page = page, x = x, y = y,
            title = "", note = "", status = PinStatus.OPEN,
        )
        pins.add(pin)
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        selectedId = pin.id
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(document.name, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                        Text(
                            "Página ${page + 1} de ${document.pageCount} · ${document.revision}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Atrás") } },
                actions = {
                    if (!twoPane) {
                        IconButton(onClick = { showList = true }) { Icon(Icons.AutoMirrored.Outlined.List, "Lista de observaciones") }
                    }
                },
            )
        },
        bottomBar = {
            BottomAppBar(
                actions = {
                    IconButton(onClick = { scope.launch { animateView(1f, Offset.Zero) } }) {
                        Icon(Icons.Outlined.CenterFocusStrong, "Ajustar a pantalla")
                    }
                    IconButton(onClick = { scope.launch { snackbar.showSnackbar("Mediciones: llegan en la fase 3") } }) {
                        Icon(Icons.Outlined.SquareFoot, "Medir")
                    }
                    PageStrip(document.pageCount, page, onSelect = { page = it; selectedId = null })
                },
                floatingActionButton = {
                    FloatingActionButton(onClick = { addPinAt(0.5f, 0.5f) }) {
                        Icon(Icons.Outlined.AddLocationAlt, "Añadir observación en el centro")
                    }
                },
            )
        },
    ) { padding ->
        Row(Modifier.fillMaxSize().padding(padding)) {
            // Lienzo del plano
            BoxWithConstraints(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(MaterialTheme.shapes.extraSmall)
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .pointerInput(Unit) {
                        detectTransformGestures { centroid, panChange, zoomChange, _ ->
                            val origin = pageOrigin(size.width.toFloat(), size.height.toFloat())
                            val old = zoom
                            val new = (old * zoomChange).coerceIn(MIN_ZOOM, MAX_ZOOM)
                            // Mantiene fijo el punto del plano que está bajo los dedos.
                            val c = centroid - origin
                            pan = (pan - c) * (new / old) + c + panChange
                            zoom = new
                        }
                    },
            ) {
                val density = LocalDensity.current
                val viewW = constraints.maxWidth.toFloat()
                val viewH = constraints.maxHeight.toFloat()
                val pageW = pageWidth(viewW, viewH)
                val pageH = pageW / PAGE_ASPECT
                val origin = pageOrigin(viewW, viewH)


                Box(
                    Modifier
                        .offset { IntOffset(origin.x.roundToInt(), origin.y.roundToInt()) }
                        .graphicsLayer {
                            transformOrigin = TransformOrigin(0f, 0f)
                            scaleX = zoom
                            scaleY = zoom
                            translationX = pan.x
                            translationY = pan.y
                        }
                        .size(with(density) { pageW.toDp() }, with(density) { pageH.toDp() })
                        .shadow(6.dp)
                        .pointerInput(page, origin) {
                            detectTapGestures(
                                onLongPress = { p -> addPinAt(p.x / size.width, p.y / size.height) },
                                onDoubleTap = { p ->
                                    scope.launch {
                                        val target = if (zoom < 2f) 3f else 1f
                                        val c = p * zoom + pan
                                        val newPan = if (target == 1f) Offset.Zero else (pan - c) * (target / zoom) + c
                                        animateView(target, newPan)
                                    }
                                },
                                onTap = { selectedId = null },
                            )
                        },
                ) {
                    SamplePlanCanvas(Modifier.fillMaxSize(), variant = page % 2)
                    pagePins.forEach { pin ->
                        val markerPx = with(density) { 36.dp.toPx() }
                        PinMarker(
                            number = pin.number,
                            status = pin.status,
                            selected = pin.id == selectedId,
                            modifier = Modifier
                                .offset {
                                    IntOffset(
                                        (pin.x * pageW - markerPx / 2).roundToInt(),
                                        (pin.y * pageH - markerPx / 2).roundToInt(),
                                    )
                                }
                                .graphicsLayer {
                                    // Compensa el zoom para que el pin conserve su tamaño en pantalla.
                                    scaleX = 1f / zoom
                                    scaleY = 1f / zoom
                                }
                                .clickable { selectedId = pin.id },
                            size = 36.dp,
                        )
                    }
                }

                if (pagePins.isEmpty()) {
                    Surface(
                        Modifier.align(Alignment.TopCenter).padding(12.dp),
                        shape = MaterialTheme.shapes.large,
                        tonalElevation = 3.dp,
                    ) {
                        Text(
                            "Mantén pulsado en el plano para añadir una observación",
                            Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }

            if (twoPane) {
                VerticalDivider()
                PinList(
                    pins = pins,
                    filter = statusFilter,
                    onFilter = { statusFilter = it },
                    onSelect = { page = it.page; selectedId = it.id },
                    modifier = Modifier.width(340.dp).fillMaxHeight(),
                )
            }
        }
    }

    if (showList) {
        ModalBottomSheet(onDismissRequest = { showList = false }) {
            PinList(
                pins = pins,
                filter = statusFilter,
                onFilter = { statusFilter = it },
                onSelect = { page = it.page; selectedId = it.id; showList = false },
                modifier = Modifier.fillMaxWidth().height(520.dp),
            )
        }
    }

    if (selected != null) {
        ModalBottomSheet(
            onDismissRequest = { selectedId = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false),
            scrimColor = Color.Transparent,
        ) {
            PinSheet(
                pin = selected,
                onChange = { updated -> pins[pins.indexOfFirst { it.id == updated.id }] = updated },
                onDelete = {
                    val index = pins.indexOfFirst { it.id == selected.id }
                    val removed = pins.removeAt(index)
                    selectedId = null
                    scope.launch {
                        val r = snackbar.showSnackbar("Observación ${removed.number} eliminada", actionLabel = "Deshacer")
                        if (r == SnackbarResult.ActionPerformed) pins.add(index, removed)
                    }
                },
            )
        }
    }
}

/** Ancho de la página ajustada a la vista, con margen. */
private fun pageWidth(viewW: Float, viewH: Float) = minOf(viewW * 0.94f, viewH * 0.94f * PAGE_ASPECT)

private fun pageOrigin(viewW: Float, viewH: Float): Offset {
    val w = pageWidth(viewW, viewH)
    return Offset((viewW - w) / 2, (viewH - w / PAGE_ASPECT) / 2)
}

@Composable
private fun PageStrip(pageCount: Int, current: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(start = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        repeat(pageCount) { i ->
            val border = if (i == current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
            Box(
                Modifier
                    .height(44.dp)
                    .aspectRatio(PAGE_ASPECT)
                    .clip(MaterialTheme.shapes.small)
                    .border(if (i == current) 2.dp else 1.dp, border, MaterialTheme.shapes.small)
                    .clickable { onSelect(i) },
            ) {
                SamplePlanCanvas(Modifier.fillMaxSize(), variant = i % 2)
                Text(
                    "${i + 1}",
                    Modifier.align(Alignment.BottomEnd).background(border).padding(horizontal = 4.dp),
                    color = MaterialTheme.colorScheme.onPrimary,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
    }
}

@Composable
private fun PinList(
    pins: List<SamplePin>,
    filter: PinStatus?,
    onFilter: (PinStatus?) -> Unit,
    onSelect: (SamplePin) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        Text("Observaciones (${pins.size})", Modifier.padding(16.dp), style = MaterialTheme.typography.titleMedium)
        LazyRow(
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item { FilterChip(selected = filter == null, onClick = { onFilter(null) }, label = { Text("Todas") }) }
            items(PinStatus.entries) { s ->
                FilterChip(selected = filter == s, onClick = { onFilter(if (filter == s) null else s) }, label = { Text(s.label()) })
            }
        }
        Spacer(Modifier.height(8.dp))
        HorizontalDivider()
        LazyColumn {
            itemsIndexed(pins.filter { filter == null || it.status == filter }, key = { _, p -> p.id }) { _, pin ->
                ListItem(
                    modifier = Modifier.clickable { onSelect(pin) },
                    leadingContent = { PinMarker(pin.number, pin.status, selected = false) },
                    headlineContent = { Text(pin.title.ifBlank { "Sin título" }, maxLines = 1) },
                    supportingContent = {
                        Text(
                            "Pág. ${pin.page + 1} · ${pin.status.label()}" + if (pin.photoCount > 0) " · ${pin.photoCount} fotos" else "",
                            maxLines = 1,
                        )
                    },
                    trailingContent = {
                        if (pin.photoCount > 0) Icon(Icons.Outlined.PhotoCamera, null, Modifier.size(18.dp))
                    },
                )
            }
        }
    }
}
