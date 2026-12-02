package com.acrodraw.pdf.ui.viewer

import androidx.compose.animation.core.animate
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.outlined.AddLocationAlt
import androidx.compose.material.icons.outlined.CenterFocusStrong
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.SquareFoot
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.LocalContentColor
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import android.app.ActivityManager
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.acrodraw.pdf.data.db.MeasurementEntity
import com.acrodraw.pdf.data.db.MeasurementType
import com.acrodraw.pdf.data.db.PageEntity
import com.acrodraw.pdf.data.db.ScaleMethod
import com.acrodraw.pdf.data.measure.MeasureMath
import com.acrodraw.pdf.data.measure.NPoint
import com.acrodraw.pdf.data.db.PinEntity
import com.acrodraw.pdf.data.db.PinStatus
import com.acrodraw.pdf.data.db.code
import com.acrodraw.pdf.ui.project.ExportProgressDialog
import com.acrodraw.pdf.ui.project.sendMail
import com.acrodraw.pdf.data.db.AnnotationEntity
import com.acrodraw.pdf.data.db.AnnotationType
import com.acrodraw.pdf.data.db.SpecialtyEntity
import com.acrodraw.pdf.data.annot.AnnotGeometry
import com.acrodraw.pdf.data.annot.DPoint
import androidx.compose.material.icons.outlined.Brush
import com.acrodraw.pdf.ui.components.PinMarker
import com.acrodraw.pdf.ui.theme.label
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

private const val MIN_ZOOM = 1f
private const val MAX_ZOOM = 40f
private const val LOUPE_MAG = 3f
private val LOUPE = 132.dp
private const val FOCUS_ZOOM = 2.5f
private val MARKER = 36.dp

/** Región de la página renderizada en alta resolución, en píxeles de la página ajustada. */
private class HiResRegion(val page: Int, val left: Float, val top: Float, val width: Float, val height: Float, val image: ImageBitmap)

/** Página ajustada a la vista con un margen del 3 % por lado. */
private fun fitPage(view: IntSize, aspect: Float): Pair<Float, Offset> {
    val w = minOf(view.width * 0.94f, view.height * 0.94f * aspect).coerceAtLeast(1f)
    val h = w / aspect
    return w to Offset((view.width - w) / 2, (view.height - h) / 2)
}

@OptIn(ExperimentalMaterial3Api::class, FlowPreview::class)
@Composable
fun ViewerScreen(twoPane: Boolean, onBack: () -> Unit, viewModel: ViewerViewModel = hiltViewModel()) {
    val document by viewModel.document.collectAsStateWithLifecycle()
    val pages by viewModel.pages.collectAsStateWithLifecycle()
    val pins by viewModel.pins.collectAsStateWithLifecycle()
    val photoCounts by viewModel.photoCounts.collectAsStateWithLifecycle()
    val fields by viewModel.fields.collectAsStateWithLifecycle()
    val addingPhoto by viewModel.addingPhoto.collectAsStateWithLifecycle()
    var photoViewerIndex by remember { mutableStateOf<Int?>(null) }

    var page by rememberSaveable { mutableIntStateOf(0) }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var showList by remember { mutableStateOf(false) }
    var statusFilter by remember { mutableStateOf<PinStatus?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val context = LocalContext.current
    val lowRam = remember {
        val am = context.getSystemService(ActivityManager::class.java)
        am == null || am.isLowRamDevice || am.memoryClass <= 256
    }

    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var viewSize by remember { mutableStateOf(IntSize.Zero) }
    var dragging by remember { mutableStateOf<Pair<String, Offset>?>(null) }

    // Mediciones
    val scales by viewModel.scales.collectAsStateWithLifecycle()
    val measurements by viewModel.measurements.collectAsStateWithLifecycle()
    var measureTool by remember { mutableStateOf<MeasureTool?>(null) }
    var draft by remember { mutableStateOf(listOf<NPoint>()) }
    var calibratePoints by remember { mutableStateOf<Pair<NPoint, NPoint>?>(null) }
    var showRatioDialog by remember { mutableStateOf(false) }
    var selectedMeasurement by remember { mutableStateOf<MeasurementEntity?>(null) }
    var loupe by remember { mutableStateOf<NPoint?>(null) }
    LaunchedEffect(page, measureTool) { draft = emptyList() }

    // Anotaciones
    val annotations by viewModel.annotations.collectAsStateWithLifecycle()
    var annotTool by remember { mutableStateOf<AnnotationType?>(null) }
    var annotColor by rememberSaveable { mutableStateOf(ANNOT_COLORS.first()) }
    var annotDraft by remember { mutableStateOf<AnnotDraft?>(null) }
    var textAt by remember { mutableStateOf<NPoint?>(null) }
    var editingAnnot by remember { mutableStateOf<AnnotationEntity?>(null) }
    val people by viewModel.people.collectAsStateWithLifecycle()
    val specialties by viewModel.specialties.collectAsStateWithLifecycle()
    val allFolders by viewModel.allFolders.collectAsStateWithLifecycle()

    val pageInfo: PageEntity? = pages.getOrNull(page)
    val aspect = pageInfo?.let { it.widthPt / it.heightPt } ?: 1.414f
    val (pageW, origin) = fitPage(viewSize, aspect)
    val pageH = pageW / aspect
    val pagePins = pins.filter { it.pageIndex == page && (statusFilter == null || it.status == statusFilter) }
    val selected = pins.firstOrNull { it.id == selectedId }
    val pageScale = scales[page]
    // Punto de una medición guardada que se está moviendo: (id, puntos provisionales).
    var movingMeasure by remember { mutableStateOf<Pair<String, List<NPoint>>?>(null) }
    val pageAnnotations = annotations.filter { it.pageIndex == page }
    val pageMeasurements = measurements.filter { it.pageIndex == page }.map { m ->
        val mv = movingMeasure
        if (mv != null && mv.first == m.id && pageInfo != null && pageScale != null) {
            m.copy(points = MeasureMath.encode(mv.second), value = ViewerViewModel.measureValue(m.type, mv.second, pageInfo, pageScale.metersPerPoint))
        } else m
    }

    fun finishDraft() {
        val tool = measureTool ?: return
        val type = when (tool) {
            MeasureTool.DISTANCE -> MeasurementType.DISTANCE
            MeasureTool.POLYLINE -> MeasurementType.POLYLINE
            MeasureTool.AREA -> MeasurementType.AREA
            MeasureTool.CALIBRATE -> {
                if (draft.size == 2) calibratePoints = draft[0] to draft[1]
                return
            }
        }
        viewModel.addMeasurement(page, type, draft)
        draft = emptyList()
    }

    fun addMeasurePoint(p: NPoint) {
        val tool = measureTool ?: return
        if (tool == MeasureTool.CALIBRATE && draft.size >= 2) return
        draft = draft + p
        when {
            tool == MeasureTool.DISTANCE && draft.size == 2 -> finishDraft()
        }
    }
    LaunchedEffect(Unit) { viewModel.messages.collect { snackbar.showSnackbar(it) } }
    LaunchedEffect(Unit) { viewModel.mail.collect { m -> sendMail(context, m.file, m.to, m.subject, m.body) } }
    val sending by viewModel.sending.collectAsStateWithLifecycle()
    sending?.let { ExportProgressDialog(it) }

    suspend fun animateView(targetZoom: Float, targetPan: Offset) {
        val z0 = zoom
        val p0 = pan
        animate(0f, 1f) { t, _ ->
            zoom = z0 + (targetZoom - z0) * t
            pan = p0 + (targetPan - p0) * t
        }
    }

    fun resetView() { zoom = 1f; pan = Offset.Zero }

    /** Centra la vista en un pin con zoom de detalle. */
    fun focusPin(pin: PinEntity) {
        if (pin.pageIndex != page) { page = pin.pageIndex; resetView() }
        selectedId = pin.id
        scope.launch {
            val (w, o) = fitPage(viewSize, pages.getOrNull(pin.pageIndex)?.let { it.widthPt / it.heightPt } ?: aspect)
            val point = Offset(pin.x * w, pin.y * w / (pages.getOrNull(pin.pageIndex)?.let { it.widthPt / it.heightPt } ?: aspect))
            val center = Offset(viewSize.width / 2f, viewSize.height / 3f)
            val z = maxOf(zoom, FOCUS_ZOOM)
            animateView(z, center - o - point * z)
        }
    }

    /** Punto donde se va a crear un pin; antes se pregunta si es observación o RFI. */
    var newPinAt by remember { mutableStateOf<Offset?>(null) }
    fun addPinAt(x: Float, y: Float) {
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        newPinAt = Offset(x, y)
    }
    newPinAt?.let { at ->
        NewPinDialog(
            onDismiss = { newPinAt = null },
            onPick = { rfi -> newPinAt = null; viewModel.addPin(page, at.x, at.y, rfi) { selectedId = it } },
        )
    }

    // Página completa a resolución media; se vuelve a pedir si cambia de página o de tamaño.
    val baseImage by produceState<ImageBitmap?>(null, page, pageW.roundToInt(), document?.id) {
        value = null
        if (pageW > 1f && document != null) {
            // En equipos con poca memoria la imagen base se queda en la resolución de pantalla.
            val width = if (lowRam) pageW.roundToInt().coerceAtMost(2048) else (pageW * 1.5f).roundToInt().coerceAtMost(3000)
            value = viewModel.renderPage(page, width)?.asImageBitmap()
        }
    }

    // Con zoom, renderiza solo la zona visible a resolución de pantalla, cuando el gesto se detiene.
    var hiRes by remember { mutableStateOf<HiResRegion?>(null) }
    LaunchedEffect(page, pageW, pageInfo, viewSize) {
        hiRes = null
        val info = pageInfo ?: return@LaunchedEffect
        snapshotFlow { zoom to pan }.debounce(220).collectLatest { (z, p) ->
            if (z < 1.4f) { hiRes = null; return@collectLatest }
            val left = ((-origin.x - p.x) / z).coerceIn(0f, pageW)
            val top = ((-origin.y - p.y) / z).coerceIn(0f, pageH)
            val right = ((viewSize.width - origin.x - p.x) / z).coerceIn(0f, pageW)
            val bottom = ((viewSize.height - origin.y - p.y) / z).coerceIn(0f, pageH)
            if (right - left < 1f || bottom - top < 1f) return@collectLatest
            val ptPerPx = info.widthPt / pageW
            val bitmap = viewModel.renderRegion(
                index = page,
                outW = ((right - left) * z).roundToInt(),
                outH = ((bottom - top) * z).roundToInt(),
                scale = z / ptPerPx,
                leftPt = left * ptPerPx,
                topPt = top * ptPerPx,
            ) ?: return@collectLatest
            hiRes = HiResRegion(page, left, top, right - left, bottom - top, bitmap.asImageBitmap())
        }
    }

    val loupePx = with(density) { LOUPE.toPx() }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(document?.name.orEmpty(), style = MaterialTheme.typography.titleMedium, maxLines = 1)
                        if (pages.isNotEmpty()) {
                            Text(
                                "Página ${page + 1} de ${pages.size} · ${pins.size} observaciones",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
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
                    IconButton(onClick = {
                        annotTool = if (annotTool != null) null else AnnotationType.CLOUD
                        measureTool = null
                        selectedId = null
                    }) {
                        Icon(
                            Icons.Outlined.Brush, "Anotar en el plano",
                            tint = if (annotTool != null) MaterialTheme.colorScheme.primary else LocalContentColor.current,
                        )
                    }
                    IconButton(onClick = {
                        measureTool = if (measureTool != null) null
                        else if (pageScale != null) MeasureTool.DISTANCE else MeasureTool.CALIBRATE
                        annotTool = null
                        selectedId = null
                    }) {
                        Icon(
                            Icons.Outlined.SquareFoot, "Medir",
                            tint = if (measureTool != null) MaterialTheme.colorScheme.primary else LocalContentColor.current,
                        )
                    }
                    if (pages.size > 1) {
                        PageStrip(pages.size, page, onSelect = { page = it; selectedId = null; resetView() })
                    }
                },
                floatingActionButton = {
                    FloatingActionButton(onClick = {
                        // Añade el pin en el centro de lo que se está viendo.
                        val cx = ((viewSize.width / 2f - origin.x - pan.x) / zoom / pageW).coerceIn(0f, 1f)
                        val cy = ((viewSize.height / 2f - origin.y - pan.y) / zoom / pageH).coerceIn(0f, 1f)
                        addPinAt(cx, cy)
                    }) {
                        Icon(Icons.Outlined.AddLocationAlt, "Añadir observación en el centro")
                    }
                },
            )
        },
    ) { padding ->
        Row(Modifier.fillMaxSize().padding(padding)) {
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(MaterialTheme.shapes.extraSmall)
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .onSizeChanged { viewSize = it }
                    .pointerInput(aspect, measureTool != null || annotTool != null) {
                        // Al medir o anotar, un dedo dibuja: el desplazamiento y el zoom se hacen con dos dedos.
                        val measuring = measureTool != null || annotTool != null
                        val slop = viewConfiguration.touchSlop
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            var pastSlop = false
                            var accZoom = 1f
                            var accPan = Offset.Zero
                            do {
                                val event = awaitPointerEvent()
                                val fingers = event.changes.count { it.pressed }
                                if (event.changes.none { it.isConsumed } && (!measuring || fingers >= 2)) {
                                    val zoomChange = event.calculateZoom()
                                    val panChange = event.calculatePan()
                                    if (!pastSlop) {
                                        accZoom *= zoomChange
                                        accPan += panChange
                                        val zoomMotion = abs(1 - accZoom) * event.calculateCentroidSize(useCurrent = false)
                                        pastSlop = zoomMotion > slop || accPan.getDistance() > slop
                                    }
                                    val centroid = event.calculateCentroid(useCurrent = false)
                                    if (pastSlop && centroid.isSpecified) {
                                        val (_, o) = fitPage(IntSize(size.width, size.height), aspect)
                                        val old = zoom
                                        val new = (old * zoomChange).coerceIn(MIN_ZOOM, MAX_ZOOM)
                                        // Mantiene fijo el punto del plano que está bajo los dedos.
                                        val c = centroid - o
                                        pan = (pan - c) * (new / old) + c + panChange
                                        zoom = new
                                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                                    }
                                }
                            } while (event.changes.any { it.pressed })
                        }
                    },
            ) {
                if (viewSize != IntSize.Zero && pageInfo != null) {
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
                            // La sombra escalada con mucho zoom es costosa en GPUs modestas: solo sin zoom.
                            .then(if (zoom < 1.05f) Modifier.shadow(6.dp) else Modifier)
                            .background(Color.White)
                            .then(if (measureTool != null) Modifier.pointerInput(page, pageW, measureTool, measurements) {
                                // Mantener, ajustar con la lupa y soltar para fijar el punto.
                                // Si se toca cerca de un punto ya marcado, se arrastra ese punto.
                                fun norm(p: Offset) = NPoint((p.x / size.width).coerceIn(0f, 1f), (p.y / size.height).coerceIn(0f, 1f))
                                fun near(a: NPoint, p: Offset, r: Float) = hypot(a.x * size.width - p.x, a.y * size.height - p.y) < r
                                val saved = measurements.filter { it.pageIndex == page }
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    val grab = 22.dp.toPx() / zoom
                                    val draftIndex = draft.indexOfFirst { near(it, down.position, grab) }
                                    val savedHit: Pair<MeasurementEntity, Int>? = if (draftIndex >= 0) null else saved.firstNotNullOfOrNull { m ->
                                        MeasureMath.decode(m.points).indexOfFirst { near(it, down.position, grab) }.takeIf { it >= 0 }?.let { m to it }
                                    }
                                    // Al mover, el punto sigue al dedo sin saltar a la posición del toque.
                                    val start = when {
                                        draftIndex >= 0 -> draft[draftIndex]
                                        savedHit != null -> MeasureMath.decode(savedHit.first.points)[savedHit.second]
                                        else -> norm(down.position)
                                    }
                                    fun current(p: Offset) = NPoint(
                                        (start.x + (p.x - down.position.x) / size.width).coerceIn(0f, 1f),
                                        (start.y + (p.y - down.position.y) / size.height).coerceIn(0f, 1f),
                                    )
                                    fun setPoint(p: NPoint) {
                                        if (draftIndex >= 0) draft = draft.toMutableList().also { it[draftIndex] = p }
                                        savedHit?.let { (m, i) ->
                                            movingMeasure = m.id to MeasureMath.decode(m.points).toMutableList().also { it[i] = p }
                                        }
                                    }
                                    val moving = draftIndex >= 0 || savedHit != null
                                    if (moving) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    var pos = down.position
                                    // Al levantar el dedo la yema rueda y el punto se corre; se usa la
                                    // posición de hace ~90 ms si el dedo ya estaba casi quieto.
                                    val history = ArrayDeque<Pair<Long, Offset>>()
                                    var released = false
                                    loupe = start
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        if (event.changes.count { it.pressed } > 1) break
                                        val c = event.changes.firstOrNull { it.id == down.id } ?: break
                                        // Si soltó sobre un pin o una etiqueta, ese elemento ya atendió el toque.
                                        if (!c.pressed) { released = !c.isConsumed || moving; break }
                                        pos = c.position
                                        history.addLast(c.uptimeMillis to pos)
                                        while (history.size > 12) history.removeFirst()
                                        loupe = current(pos)
                                        if (moving) setPoint(current(pos))
                                    }
                                    loupe = null
                                    if (released) {
                                        val now = history.lastOrNull()?.first ?: 0L
                                        val settled = history.lastOrNull { now - it.first >= 90 }?.second
                                        if (settled != null && (settled - pos).getDistance() < 24.dp.toPx()) pos = settled
                                    }
                                    val end = current(pos)
                                    when {
                                        savedHit != null -> {
                                            val (m, i) = savedHit
                                            val pts = MeasureMath.decode(m.points).toMutableList().also { it[i] = end }
                                            val info = pageInfo
                                            val mpp = pageScale?.metersPerPoint
                                            if (released && info != null && mpp != null) {
                                                viewModel.updateMeasurement(
                                                    m.copy(points = MeasureMath.encode(pts), value = ViewerViewModel.measureValue(m.type, pts, info, mpp)),
                                                )
                                            }
                                            movingMeasure = null
                                        }
                                        draftIndex >= 0 -> if (!released) setPoint(start)
                                        released -> {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            addMeasurePoint(end)
                                        }
                                    }
                                }
                            } else Modifier)
                            .then(if (annotTool != null) Modifier.pointerInput(page, pageW, annotTool, annotColor, pageAnnotations) {
                                val tool = annotTool ?: return@pointerInput
                                fun norm(p: Offset) = NPoint((p.x / size.width).coerceIn(0f, 1f), (p.y / size.height).coerceIn(0f, 1f))
                                val slop = viewConfiguration.touchSlop
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    val start = norm(down.position)
                                    var pts = listOf(start)
                                    var moved = false
                                    var cancelled = false
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        // Dos dedos: es zoom o desplazamiento, se descarta el dibujo.
                                        if (event.changes.count { it.pressed } > 1) { cancelled = true; break }
                                        val c = event.changes.firstOrNull { it.id == down.id } ?: break
                                        if (!c.pressed) break
                                        if (!moved && (c.position - down.position).getDistance() > slop) moved = true
                                        if (moved && tool != AnnotationType.TEXT) {
                                            pts = if (tool == AnnotationType.PEN) pts + norm(c.position) else listOf(start, norm(c.position))
                                            annotDraft = AnnotDraft(tool, pts, annotColor)
                                            c.consume()
                                        }
                                    }
                                    annotDraft = null
                                    if (cancelled) return@awaitEachGesture
                                    if (!moved || tool == AnnotationType.TEXT) {
                                        // Toque: editar la anotación tocada o, con Texto, escribir uno nuevo.
                                        val tol = 14.dp.toPx() / zoom
                                        val hit = pageAnnotations.lastOrNull { a ->
                                            AnnotGeometry.hit(
                                                a.type, MeasureMath.decode(a.points), a.text, a.weight,
                                                size.width.toFloat(), size.height.toFloat(), DPoint(down.position.x, down.position.y), tol,
                                            )
                                        }
                                        if (hit != null) editingAnnot = hit
                                        else if (tool == AnnotationType.TEXT) textAt = start
                                        return@awaitEachGesture
                                    }
                                    val end = pts.last()
                                    val big = hypot((end.x - start.x) * size.width, (end.y - start.y) * size.height) > 12.dp.toPx() / zoom
                                    if (big) {
                                        val saved = if (tool == AnnotationType.PEN) AnnotGeometry.simplify(pts, 0.0015f / zoom) else pts
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        viewModel.addAnnotation(page, tool, saved, "", annotColor, 1f)
                                    }
                                }
                            } else Modifier)
                            .pointerInput(page, pageW, pagePins, measureTool, annotTool) {
                                if (measureTool != null || annotTool != null) return@pointerInput
                                detectTapGestures(
                                    onLongPress = { p ->
                                        // Si se mantuvo pulsado sobre un pin, lo gestiona el arrastre del pin.
                                        val grab = with(density) { MARKER.toPx() } / 2 / zoom
                                        val onPin = pagePins.any { hypot(it.x * pageW - p.x, it.y * pageH - p.y) < grab }
                                        if (!onPin) addPinAt(p.x / size.width, p.y / size.height)
                                    },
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
                        val img = baseImage
                        if (img != null) {
                            Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                        } else {
                            CircularProgressIndicator(Modifier.align(Alignment.Center))
                        }
                        hiRes?.takeIf { it.page == page }?.let { r ->
                            Image(
                                r.image, null,
                                Modifier
                                    .offset { IntOffset(r.left.roundToInt(), r.top.roundToInt()) }
                                    .size(with(density) { r.width.toDp() }, with(density) { r.height.toDp() }),
                                contentScale = ContentScale.FillBounds,
                            )
                        }

                        AnnotOverlay(pageAnnotations, annotDraft?.takeIf { annotTool != null })

                        MeasureOverlay(
                            measurements = pageMeasurements,
                            draft = draft,
                            draftTool = measureTool,
                            pageW = pageW,
                            pageH = pageH,
                            zoom = zoom,
                            onSelect = { selectedMeasurement = it },
                        )

                        val markerPx = with(density) { MARKER.toPx() }
                        pagePins.forEach { pin ->
                            val pos = dragging?.takeIf { it.first == pin.id }?.second ?: Offset(pin.x, pin.y)
                            key(pin.id) {
                                PinMarker(
                                    number = if (pin.isRfi) pin.rfiNumber ?: pin.number else pin.number,
                                    rfi = pin.isRfi,
                                    status = pin.status,
                                    selected = pin.id == selectedId || dragging?.first == pin.id,
                                    size = MARKER,
                                    modifier = Modifier
                                        .offset {
                                            IntOffset(
                                                (pos.x * pageW - markerPx / 2).roundToInt(),
                                                (pos.y * pageH - markerPx / 2).roundToInt(),
                                            )
                                        }
                                        .graphicsLayer {
                                            // Compensa el zoom para que el pin conserve su tamaño en pantalla.
                                            scaleX = 1f / zoom
                                            scaleY = 1f / zoom
                                        }
                                        .pointerInput(pin.id, pageW) {
                                            detectDragGesturesAfterLongPress(
                                                onDragStart = {
                                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    dragging = pin.id to Offset(pin.x, pin.y)
                                                },
                                                onDrag = { change, delta ->
                                                    change.consume()
                                                    val d = dragging ?: return@detectDragGesturesAfterLongPress
                                                    // El pin no escala con el zoom: un píxel de dedo = 1/zoom píxeles de página.
                                                    val next = d.second + Offset(delta.x / (zoom * pageW), delta.y / (zoom * pageH))
                                                    dragging = d.first to Offset(next.x.coerceIn(0f, 1f), next.y.coerceIn(0f, 1f))
                                                },
                                                onDragEnd = {
                                                    dragging?.let { (id, p) -> viewModel.movePin(id, p.x, p.y) }
                                                    dragging = null
                                                },
                                                onDragCancel = { dragging = null },
                                            )
                                        }
                                        .clickable { selectedId = pin.id },
                                )
                            }
                        }
                    }
                }

                loupe?.let { p ->
                    // La lupa va por encima del dedo (o debajo si no cabe) para no taparla.
                    val finger = origin + pan + Offset(p.x * pageW, p.y * pageH) * zoom
                    val gap = with(density) { 56.dp.toPx() }
                    val above = finger.y - gap - loupePx
                    val top = if (above >= 0f) above else finger.y + gap
                    val left = (finger.x - loupePx / 2).coerceIn(0f, (viewSize.width - loupePx).coerceAtLeast(0f))
                    Loupe(
                        point = p,
                        base = baseImage,
                        detail = hiRes?.takeIf { it.page == page }?.image,
                        detailRect = hiRes?.takeIf { it.page == page }?.let { Rect(it.left, it.top, it.left + it.width, it.top + it.height) },
                        pageW = pageW,
                        pageH = pageH,
                        mag = zoom * LOUPE_MAG,
                        draft = if (movingMeasure != null) emptyList() else draft,
                        closeArea = measureTool == MeasureTool.AREA,
                        modifier = Modifier
                            .offset { IntOffset(left.roundToInt(), top.roundToInt()) }
                            .size(LOUPE),
                    )
                }

                val tool = measureTool
                if (tool != null && pageInfo != null) {
                    val live = pageScale?.let { s ->
                        when (tool) {
                            MeasureTool.POLYLINE, MeasureTool.DISTANCE ->
                                MeasureMath.formatLength(ViewerViewModel.measureValue(MeasurementType.POLYLINE, draft, pageInfo, s.metersPerPoint))
                            MeasureTool.AREA ->
                                MeasureMath.formatArea(ViewerViewModel.measureValue(MeasurementType.AREA, draft, pageInfo, s.metersPerPoint))
                            MeasureTool.CALIBRATE -> null
                        }
                    }
                    MeasureToolbar(
                        tool = tool,
                        points = draft.size,
                        live = live,
                        scaleLabel = pageScale?.let { it.ratioLabel.ifBlank { "1:" + MeasureMath.ratioOf(it.metersPerPoint).roundToInt() } },
                        onTool = { measureTool = it },
                        onRatio = { showRatioDialog = true },
                        onUndo = { draft = draft.dropLast(1) },
                        onFinish = { finishDraft() },
                        onClose = { measureTool = null },
                        modifier = Modifier.align(Alignment.TopCenter).padding(12.dp).fillMaxWidth(),
                    )
                } else if (annotTool != null) {
                    AnnotToolbar(
                        tool = annotTool!!,
                        color = annotColor,
                        canUndo = pageAnnotations.isNotEmpty(),
                        onTool = { annotTool = it },
                        onColor = { annotColor = it },
                        onUndo = { pageAnnotations.maxByOrNull { it.createdAt }?.let { viewModel.deleteAnnotation(it) } },
                        onClose = { annotTool = null },
                        modifier = Modifier.align(Alignment.TopCenter).padding(12.dp).fillMaxWidth(),
                    )
                } else if (pageInfo != null && pins.none { it.pageIndex == page }) {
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
                    photoCounts = photoCounts,
                    filter = statusFilter,
                    onFilter = { statusFilter = it },
                    onSelect = { focusPin(it) },
                    modifier = Modifier.width(340.dp).fillMaxHeight(),
                )
            }
        }
    }

    calibratePoints?.let { (a, b) ->
        CalibrateDistanceDialog(
            onDismiss = { calibratePoints = null },
            onConfirm = { meters ->
                val info = pageInfo
                val mpp = info?.let { MeasureMath.metersPerPointFromTwoPoints(a, b, it.widthPt, it.heightPt, meters) }
                if (mpp != null) {
                    viewModel.saveScale(page, ScaleMethod.TWO_POINTS, mpp, "1:" + MeasureMath.ratioOf(mpp).roundToInt())
                    measureTool = MeasureTool.DISTANCE
                } else {
                    scope.launch { snackbar.showSnackbar("Los dos puntos están demasiado juntos. Vuelve a intentarlo.") }
                }
                calibratePoints = null
            },
        )
    }

    if (showRatioDialog) {
        CalibrateRatioDialog(
            onDismiss = { showRatioDialog = false },
            onConfirm = { ratio ->
                viewModel.saveScale(page, ScaleMethod.RATIO, MeasureMath.metersPerPointFromRatio(ratio), "1:" + ratio.roundToInt())
                showRatioDialog = false
                measureTool = MeasureTool.DISTANCE
            },
        )
    }

    selectedMeasurement?.let { m ->
        MeasurementDialog(
            m = m,
            onSave = { label -> viewModel.updateMeasurement(m.copy(label = label)); selectedMeasurement = null },
            onDelete = { viewModel.deleteMeasurement(m); selectedMeasurement = null },
            onDismiss = { selectedMeasurement = null },
        )
    }

    textAt?.let { at ->
        AnnotTextDialog(
            initial = "",
            onDismiss = { textAt = null },
            onConfirm = { text ->
                viewModel.addAnnotation(page, AnnotationType.TEXT, listOf(at), text, annotColor, 1f)
                textAt = null
            },
        )
    }

    editingAnnot?.let { a ->
        AnnotEditDialog(
            a = a,
            onSave = { viewModel.updateAnnotation(it); editingAnnot = null },
            onDelete = {
                viewModel.deleteAnnotation(a)
                editingAnnot = null
                scope.launch {
                    val r = snackbar.showSnackbar("${a.type.label()} borrada", actionLabel = "Deshacer")
                    if (r == SnackbarResult.ActionPerformed) viewModel.restoreAnnotation()
                }
            },
            onDismiss = { editingAnnot = null },
        )
    }

    if (showList) {
        ModalBottomSheet(onDismissRequest = { showList = false }) {
            PinList(
                pins = pins,
                photoCounts = photoCounts,
                filter = statusFilter,
                onFilter = { statusFilter = it },
                onSelect = { showList = false; focusPin(it) },
                modifier = Modifier.fillMaxWidth().height(520.dp),
            )
        }
    }

    if (selected != null && dragging == null) {
        ModalBottomSheet(
            onDismissRequest = { selectedId = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            scrimColor = Color.Transparent,
        ) {
            val photos by remember(selected.id) { viewModel.photosOf(selected.id) }.collectAsStateWithLifecycle(emptyList())
            val values by remember(selected.id) { viewModel.valuesOf(selected.id) }.collectAsStateWithLifecycle(emptyMap())
            val events by remember(selected.id) { viewModel.eventsOf(selected.id) }.collectAsStateWithLifecycle(emptyList())
            val pinFiles by remember(selected.id) { viewModel.attachmentsOf(selected.id) }.collectAsStateWithLifecycle(emptyList())
            val docSpecialty = document?.specialtyId
            PinSheet(
                pin = selected,
                photos = photos,
                fields = fields,
                values = values,
                addingPhoto = addingPhoto,
                newCameraTarget = viewModel::newCameraTarget,
                onAddPhotos = { uris, cleanup -> viewModel.addPhotos(selected.id, uris, cleanup) },
                onOpenPhoto = { photoViewerIndex = it },
                onFieldChange = { fieldId, value -> viewModel.setFieldValue(selected.id, fieldId, value) },
                onChange = viewModel::updatePin,
                onSetRfi = viewModel::setRfi,
                people = people,
                specialties = specialties,
                preferredSpecialty = topSpecialty(docSpecialty, allFolders),
                events = events,
                onAddPerson = { name -> viewModel.addPerson(name, topSpecialty(docSpecialty, allFolders)) },
                onAddEvent = { type, text, author, status, files -> viewModel.addEvent(selected, type, text, author, status, files) },
                attachments = pinFiles.groupBy { it.eventId },
                nameOf = viewModel::attachmentName,
                onMail = { viewModel.mailPin(selected) },
                onDeleteEvent = viewModel::deleteEvent,
                onDelete = {
                    val removed = selected
                    viewModel.deletePin(removed)
                    selectedId = null
                    scope.launch {
                        val r = snackbar.showSnackbar("${removed.code} eliminada", actionLabel = "Deshacer")
                        if (r == SnackbarResult.ActionPerformed) viewModel.restorePin(removed) else viewModel.purgeDeleted()
                    }
                },
            )
            photoViewerIndex?.let { start ->
                PhotoViewer(
                    photos = photos,
                    startIndex = start,
                    onCaption = viewModel::updateCaption,
                    onDelete = viewModel::deletePhoto,
                    onDismiss = { photoViewerIndex = null },
                )
            }
        }
    }
}

/** Especialidad de primer nivel que contiene la carpeta [folderId]. */
private fun topSpecialty(folderId: String?, folders: List<SpecialtyEntity>): String? {
    var id = folderId ?: return null
    var guard = 0
    while (guard++ < 50) {
        val f = folders.firstOrNull { it.id == id } ?: return null
        id = f.parentId ?: return f.id
    }
    return null
}

@Composable
private fun PageStrip(pageCount: Int, current: Int, onSelect: (Int) -> Unit) {
    Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(start = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        repeat(pageCount) { i ->
            val active = i == current
            Box(
                Modifier
                    .size(40.dp)
                    .clip(MaterialTheme.shapes.small)
                    .background(if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.small)
                    .clickable { onSelect(i) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "${i + 1}",
                    color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

@Composable
private fun PinList(
    pins: List<PinEntity>,
    photoCounts: Map<String, Int>,
    filter: PinStatus?,
    onFilter: (PinStatus?) -> Unit,
    onSelect: (PinEntity) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        Text("Observaciones (${pins.size})", Modifier.padding(16.dp), style = MaterialTheme.typography.titleMedium)
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item { FilterChip(selected = filter == null, onClick = { onFilter(null) }, label = { Text("Todas") }) }
            items(PinStatus.entries) { s ->
                FilterChip(selected = filter == s, onClick = { onFilter(if (filter == s) null else s) }, label = { Text(s.label()) })
            }
        }
        Spacer(Modifier.height(8.dp))
        HorizontalDivider()
        val shown = pins.filter { filter == null || it.status == filter }
        if (shown.isEmpty()) {
            Text(
                if (pins.isEmpty()) "Todavía no hay observaciones en este plano." else "Ninguna observación con ese estado.",
                Modifier.padding(16.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        LazyColumn {
            items(shown, key = { it.id }) { pin ->
                ListItem(
                    modifier = Modifier.clickable { onSelect(pin) },
                    leadingContent = { PinMarker(if (pin.isRfi) pin.rfiNumber ?: pin.number else pin.number, pin.status, selected = false, rfi = pin.isRfi) },
                    headlineContent = {
                        Text(pin.code + " · " + pin.title.ifBlank { "Sin título" }, maxLines = 1)
                    },
                    supportingContent = {
                        Text("Pág. ${pin.pageIndex + 1} · ${pin.status.label(pin.isRfi)}" + if (pin.note.isNotBlank()) " · ${pin.note}" else "", maxLines = 1)
                    },
                    trailingContent = {
                        photoCounts[pin.id]?.let { n ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Outlined.PhotoCamera, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(Modifier.width(4.dp))
                                Text("$n", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    },
                )
            }
        }
    }
}
