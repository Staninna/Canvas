package com.sameerasw.canvas.fork.ui

import android.view.MotionEvent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import com.sameerasw.canvas.SettingsRepository
import com.sameerasw.canvas.data.TextItem
import com.sameerasw.canvas.model.DrawStroke
import com.sameerasw.canvas.model.PenStyle
import com.sameerasw.canvas.model.ShapeType
import com.sameerasw.canvas.model.StylusPoint
import com.sameerasw.canvas.fork.projects.ItemRef
import com.sameerasw.canvas.fork.projects.Measurement
import com.sameerasw.canvas.fork.projects.PageContent
import com.sameerasw.canvas.fork.projects.Similarity
import com.sameerasw.canvas.fork.projects.textLook
import com.sameerasw.canvas.fork.projects.PhotoStore
import com.sameerasw.canvas.fork.projects.PlacedImage
import com.sameerasw.canvas.fork.projects.RotatedShape
import com.sameerasw.canvas.fork.ui.PageRenderer.drawMeasurement
import com.sameerasw.canvas.fork.ui.PageRenderer.drawPage
import com.sameerasw.canvas.ui.drawing.BackgroundDrawer
import com.sameerasw.canvas.ui.drawing.StrokeDrawer
import com.sameerasw.canvas.ui.drawing.StrokeDrawer.drawPressureSensitiveStroke
import com.sameerasw.canvas.ui.drawing.StrokeDrawer.drawScribbleStroke
import com.sameerasw.canvas.utils.HapticUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

/** What the current touch sequence turned out to be. */
private enum class GestureMode {
    /** Drawing with the active tool (pen, arrow, shape, eraser). */
    DRAW,

    /** One finger moving the canvas (hand tool, or dragging empty space with the text tool). */
    PAN,

    /** Two or more fingers: pinch to zoom and pan together. */
    TRANSFORM,

    /** Text tool, finger down but not moved yet: becomes a tap, a text drag or a pan. */
    TEXT_PENDING,

    /** Moving an existing text item. */
    TEXT_DRAG,

    /** Move tool, finger down but not moved yet: becomes a tap (select a photo), a photo drag or a pan. */
    HAND_PENDING,

    /** Moving the selected item. */
    ITEM_MOVE,

    /** Resizing the selected item from its corner handle. */
    ITEM_SCALE,

    /** Turning the selected item with the handle above it. */
    ITEM_ROTATE,

    /** Measure tool on an existing measurement, not moved yet: becomes a tap (edit) or a move. */
    MEASURE_PENDING,

    /** Moving a measurement's end, or the whole measurement. */
    MEASURE_MOVE,

    /** The rest of a gesture we are done with (e.g. a palm resting after the stylus lifted). */
    IGNORE
}

/** Taps with two or three fingers shorter than this undo/redo. */
private const val MULTI_FINGER_TAP_TIMEOUT_MS = 300L

/**
 * The drawing surface.
 *
 * Gestures, all handled by one detector so they never fight each other:
 * - one finger / stylus: use the current tool (a tap with the pen leaves a dot)
 * - two fingers: pinch to zoom around the fingers and pan; a quick two-finger tap undoes
 * - three-finger tap: redo
 * - a second finger landing while a finger stroke is in progress cancels that stroke and zooms
 *   instead; while drawing with a stylus, extra touches (a resting palm) are ignored
 * - text tool: tap to add or edit text, drag a text item to move it, drag elsewhere to pan
 * - measure tool: drag to draw a dimension line, tap one to edit it, drag its end dot to move
 *   that end or drag the line / label to move the whole measurement
 * - move tool: drag to pan; tap anything (stroke, shape, text, measurement, photo) to select it,
 *   then drag it to move it, drag its corner handle to resize it or the handle above it to turn it
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun CanvasSurface(
    viewport: CanvasViewportState,
    currentTool: ForkTool,
    strokes: List<DrawStroke>,
    texts: List<TextItem>,
    measurements: List<Measurement>,
    shapes: List<RotatedShape>,
    pendingMeasurement: Measurement?,
    penWidth: Float,
    currentColor: Color,
    currentPenStyle: PenStyle,
    currentShapeType: ShapeType,
    arrowWidth: Float,
    lineArrow: Boolean,
    shapeWidth: Float,
    shapeFilled: Boolean,
    eraserRadiusPx: Float,
    measureWidth: Float,
    measureLabelSizePx: Float,
    canvasBackground: SettingsRepository.CanvasBackgroundType,
    fingerGesturesEnabled: Boolean,
    images: List<PlacedImage>,
    selection: ItemRef?,
    selectionOutline: List<Offset>?,
    /** What is drawn: visible layers only, in layer order (see PageContent.renderView). */
    view: PageContent,
    /** Whether an item may be picked, moved or erased (its layer is visible and unlocked). */
    canEdit: (ItemRef) -> Boolean,
    modifier: Modifier = Modifier,
    onSelect: (ItemRef?) -> Unit,
    onSelectionTransformStart: () -> Boolean,
    onSelectionTransform: (Similarity) -> Unit,
    onSelectionTransformEnd: () -> Unit,
    onAddStroke: (DrawStroke) -> Unit,
    onErase: (strokes: Set<DrawStroke>, textIds: Set<Long>, measurementIds: Set<Long>, shapeIds: Set<Long>) -> Unit,
    onAddShape: (RotatedShape) -> Unit,
    onMeasure: (start: Offset, end: Offset, width: Float, labelSize: Float) -> Unit,
    onMeasurementTap: (id: Long?) -> Unit,
    onAddLine: (Measurement) -> Unit,
    onMeasurementMoveStart: (id: Long) -> Boolean,
    onMeasurementMove: (Measurement) -> Unit,
    onMeasurementMoveEnd: () -> Unit,
    onTextTap: (world: Offset, hitTextId: Long?) -> Unit,
    onMoveText: (id: Long, x: Float, y: Float) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onDrawingChange: (Boolean) -> Unit,
    onStylusButtonPressed: () -> Unit
) {
    val haptics = LocalHapticFeedback.current
    // A strong blue reads on white handles, dark canvases and photos alike
    val selectionColor = Color(0xFF1B6EF3)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // The gesture loop is started once; it reads the latest values through these.
    val tool by rememberUpdatedState(currentTool)
    val strokeColor by rememberUpdatedState(currentColor)
    val penWidthNow by rememberUpdatedState(penWidth)
    val penStyle by rememberUpdatedState(currentPenStyle)
    val shapeType by rememberUpdatedState(currentShapeType)
    val arrowWidthNow by rememberUpdatedState(arrowWidth)
    val lineArrowNow by rememberUpdatedState(lineArrow)
    val addLine by rememberUpdatedState(onAddLine)
    val shapeWidthNow by rememberUpdatedState(shapeWidth)
    val shapeFilledNow by rememberUpdatedState(shapeFilled)
    val eraserRadius by rememberUpdatedState(eraserRadiusPx)
    val textsNow by rememberUpdatedState(texts)
    val measurementsNow by rememberUpdatedState(measurements)
    val shapesNow by rememberUpdatedState(shapes)
    val addShape by rememberUpdatedState(onAddShape)
    val measureWidthNow by rememberUpdatedState(measureWidth)
    val measureLabelNow by rememberUpdatedState(measureLabelSizePx)
    val measure by rememberUpdatedState(onMeasure)
    val measurementTap by rememberUpdatedState(onMeasurementTap)
    val measureMoveStart by rememberUpdatedState(onMeasurementMoveStart)
    val measureMove by rememberUpdatedState(onMeasurementMove)
    val measureMoveEnd by rememberUpdatedState(onMeasurementMoveEnd)
    val imagesNow by rememberUpdatedState(images)
    val selectionNow by rememberUpdatedState(selection)
    val viewNow by rememberUpdatedState(view)
    val editable by rememberUpdatedState(canEdit)
    val outlineNow by rememberUpdatedState(selectionOutline)
    val select by rememberUpdatedState(onSelect)
    val itemStart by rememberUpdatedState(onSelectionTransformStart)
    val itemTransform by rememberUpdatedState(onSelectionTransform)
    val itemEnd by rememberUpdatedState(onSelectionTransformEnd)
    val uiDensity = LocalDensity.current
    val rotateHandleGapPx = with(uiDensity) { 34.dp.toPx() }
    val snapReachPx = with(uiDensity) { 16.dp.toPx() }
    val labelSize = remember(images) { PageRenderer.pageLabelSize(images) }
    val labelLayout = remember(view.measurements, labelSize, viewport.rotation) {
        PageRenderer.labelLayout(context, view.measurements, labelSize, viewport.rotation)
    }
    val labelLayoutNow by rememberUpdatedState(labelLayout)
    val selectionPadPx = with(uiDensity) { 10.dp.toPx() }
    val cornerHalfPx = with(uiDensity) { 6.dp.toPx() }
    val rotateRadiusPx = with(uiDensity) { 15.dp.toPx() }
    val touchReachPx = with(uiDensity) { 26.dp.toPx() }
    val onePx = with(uiDensity) { 1.dp.toPx() }
    val handleRadiusPx = with(LocalDensity.current) { 14.dp.toPx() }
    val fingerGestures by rememberUpdatedState(fingerGesturesEnabled)
    val addStroke by rememberUpdatedState(onAddStroke)
    val strokesNow by rememberUpdatedState(strokes)
    val erase by rememberUpdatedState(onErase)
    val textTap by rememberUpdatedState(onTextTap)
    val moveText by rememberUpdatedState(onMoveText)
    val undo by rememberUpdatedState(onUndo)
    val redo by rememberUpdatedState(onRedo)
    val drawingChange by rememberUpdatedState(onDrawingChange)
    val stylusButton by rememberUpdatedState(onStylusButtonPressed)

    // In-progress stroke, in world coordinates
    val currentStroke = remember { mutableStateListOf<Offset>() }
    val currentStylusPoints = remember { mutableStateListOf<StylusPoint>() }
    var strokeIsStylus by remember { mutableStateOf(false) }
    var activeTool by remember { mutableStateOf<ForkTool?>(null) }
    var eraserCursor by remember { mutableStateOf<Offset?>(null) }
    var draggingTextId by remember { mutableStateOf<Long?>(null) }
    var textDragDelta by remember { mutableStateOf(Offset.Zero) }
    val stylusButtonDown = remember { mutableStateOf(false) }
    // Erased during the current gesture: hidden right away, removed in one undo step at the end
    var erasedStrokes by remember { mutableStateOf<List<DrawStroke>>(emptyList()) }
    var erasedTextIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var erasedMeasurementIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var erasedShapeIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    // Line / measure ends caught by snapping while drawing (page units), shown with a ring
    var snapStart by remember { mutableStateOf<Offset?>(null) }
    var snapEnd by remember { mutableStateOf<Offset?>(null) }

    // The page's photos, decoded once each at a size that lets all of them fit in memory
    // together; when photos are added, the ones already shown are decoded again smaller.
    val bitmaps = remember { mutableStateMapOf<String, ImageBitmap>() }
    val decodedAt = remember { HashMap<String, Int>() }
    val files = remember(images) { images.map { it.file }.distinct() }
    LaunchedEffect(files) {
        bitmaps.keys.filter { it !in files }.forEach { bitmaps.remove(it); decodedAt.remove(it) }
        val maxSide = PhotoStore.budgetSide(files.size)
        for (f in files) {
            if (f in bitmaps && decodedAt[f] == maxSide) continue
            val bmp = withContext(Dispatchers.IO) { PhotoStore.decode(context, f, maxSide) }
            if (bmp != null) {
                bitmaps[f] = bmp.asImageBitmap()
                decodedAt[f] = maxSide
            } else {
                android.util.Log.w("CanvasSurface", "Photo missing or too large: $f")
            }
        }
    }

    fun pageNow() = PageContent(strokesNow, textsNow, measurementsNow, imagesNow, shapesNow)

    /** Which kind of line item the current tool works on (measure tool: measurements, line tool: lines). */
    fun kindFor(tool: ForkTool): String? = when (tool) {
        ForkTool.MEASURE -> Measurement.KIND_MEASURE
        ForkTool.LINE -> Measurement.KIND_LINE
        else -> null
    }

    /**
     * Where a line or measurement end should snap to: the nearest end of another line or
     * measurement, end of a drawn straight line or arrow, or corner of a shape, within a fixed
     * reach on screen. [except] leaves one item out (the one being moved).
     */
    fun snapTarget(screen: Offset, except: Long? = null): Offset? {
        val points = ArrayList<Offset>()
        // Only what can be seen snaps
        viewNow.measurements.forEach { if (it.id != except) { points += it.start; points += it.end } }
        viewNow.strokes.forEach { st ->
            val pts = st.points
            if (pts.size >= 2 && (st.isArrow || st.shapeType == ShapeType.LINE)) { points += pts.first(); points += pts.last() }
            if (pts.size >= 2 && st.shapeType == ShapeType.RECTANGLE) {
                val a = pts.first()
                val b = pts.last()
                points += listOf(a, Offset(b.x, a.y), b, Offset(a.x, b.y))
            }
        }
        viewNow.shapes.forEach { points += it.outline() }
        return points.minByOrNull { (viewport.toScreen(it) - screen).getDistance() }
            ?.takeIf { (viewport.toScreen(it) - screen).getDistance() <= snapReachPx }
    }

    fun outlineCenter(o: List<Offset>) = Offset(o.sumOf { it.x.toDouble() }.toFloat() / o.size, o.sumOf { it.y.toDouble() }.toFloat() / o.size)

    /**
     * The selection box on screen: the item's box (page corners [o]) grown by a fixed margin on
     * screen, so it never hugs the item, plus where the turn handle sits above its top edge.
     */
    class SelectionGeometry(val corners: List<Offset>, val topMid: Offset, val rotate: Offset, val center: Offset)

    fun selectionGeometry(o: List<Offset>): SelectionGeometry {
        val sc = o.map { viewport.toScreen(it) }
        fun unit(v: Offset): Offset {
            val l = v.getDistance()
            return if (l < 0.001f) Offset.Zero else v / l
        }
        var ux = unit(sc[1] - sc[0])
        var uy = unit(sc[3] - sc[0])
        // A box that is flat in one direction (a straight line) still gets a proper frame
        if (ux == Offset.Zero && uy == Offset.Zero) { ux = Offset(1f, 0f); uy = Offset(0f, 1f) }
        if (ux == Offset.Zero) ux = Offset(uy.y, -uy.x)
        if (uy == Offset.Zero) uy = Offset(-ux.y, ux.x)
        val signs = listOf(-1f to -1f, 1f to -1f, 1f to 1f, -1f to 1f)
        val corners = sc.mapIndexed { i, p -> p + ux * (signs[i].first * selectionPadPx) + uy * (signs[i].second * selectionPadPx) }
        val center = Offset(corners.sumOf { it.x.toDouble() }.toFloat() / 4f, corners.sumOf { it.y.toDouble() }.toFloat() / 4f)
        val topMid = (corners[0] + corners[1]) / 2f
        return SelectionGeometry(corners, topMid, topMid - uy * rotateHandleGapPx, center)
    }

    /** Whether the screen point [p] is inside the (possibly turned) quad [q]. */
    fun insideQuad(q: List<Offset>, p: Offset): Boolean {
        var sign = 0f
        for (i in 0 until 4) {
            val a = q[i]
            val b = q[(i + 1) % 4]
            val cross = (b.x - a.x) * (p.y - a.y) - (b.y - a.y) * (p.x - a.x)
            if (cross != 0f) {
                if (sign == 0f) sign = kotlin.math.sign(cross) else if (kotlin.math.sign(cross) != sign) return false
            }
        }
        return true
    }

    fun hitMeasurement(world: Offset, threshold: Float, kindFilter: String? = null): Measurement? =
        measurementsNow.lastOrNull { m ->
            (kindFilter == null || m.isLine == (kindFilter == Measurement.KIND_LINE)) &&
                editable(ItemRef.Measure(m.id)) &&
                PageRenderer.hitsMeasurement(m, world, threshold, labelLayoutNow[m.id])
        }

    fun hitText(world: Offset, slop: Float): TextItem? =
        textsNow.lastOrNull { editable(ItemRef.Text(it.id)) && TextBounds.hit(context, it, viewNow.textLook(it.id), world, slop) }

    fun strokeHit(stroke: DrawStroke, world: Offset, threshold: Float): Boolean {
        val pts = stroke.points
        if (pts.isEmpty()) return false
        if ((stroke.isArrow || stroke.shapeType != null) && pts.size >= 2) {
            val a = pts.first()
            val b = pts.last()
            return world.x in (minOf(a.x, b.x) - threshold)..(maxOf(a.x, b.x) + threshold) &&
                world.y in (minOf(a.y, b.y) - threshold)..(maxOf(a.y, b.y) + threshold)
        }
        if (pts.size == 1) return hypot(world.x - pts[0].x, world.y - pts[0].y) < threshold
        for (i in 0 until pts.size - 1) {
            val p1 = pts[i]
            val p2 = pts[i + 1]
            val dx = p2.x - p1.x
            val dy = p2.y - p1.y
            val lenSq = dx * dx + dy * dy
            val t = if (lenSq == 0f) 0f else
                (((world.x - p1.x) * dx + (world.y - p1.y) * dy) / lenSq).coerceIn(0f, 1f)
            if (hypot(world.x - (p1.x + t * dx), world.y - (p1.y + t * dy)) < threshold) return true
        }
        return false
    }

    Canvas(
        modifier = modifier
            .pointerInteropFilter { event ->
                // S Pen side button: toggles pen/eraser, and erases while held
                if (event.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS) {
                    val pressed = (event.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY) != 0
                    val was = stylusButtonDown.value
                    stylusButtonDown.value = pressed
                    if (pressed && !was) stylusButton()
                }
                false // never consume: the gesture detector below still sees everything
            }
            .pointerInput(Unit) {
                val slop = viewConfiguration.touchSlop
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val isStylus = down.type == PointerType.Stylus || down.type == PointerType.Eraser
                    val effectiveTool = when {
                        down.type == PointerType.Eraser || stylusButtonDown.value -> ForkTool.ERASER
                        else -> tool
                    }
                    val downWorld = viewport.toWorld(down.position)
                    val primaryId = down.id
                    val startTime = down.uptimeMillis
                    var lastTime = startTime
                    var maxPointers = 1
                    var travel = 0f
                    var transformTravel = 0f
                    var drawingNotified = false
                    var hapticJob: Job? = null
                    var speed = 0f
                    var lastSpeedTime = startTime
                    var lastSpeedPos = down.position
                    val textHit = if (effectiveTool == ForkTool.TEXT) {
                        hitText(downWorld, slop / viewport.scale)
                    } else null

                    fun eraseAt(screen: Offset) {
                        eraserCursor = screen
                        val world = viewport.toWorld(screen)
                        val threshold = eraserRadius / viewport.scale
                        // Only what is on a visible, unlocked layer can be erased
                        val hitStrokes = strokesNow.indices.filter { i ->
                            val s = strokesNow[i]
                            erasedStrokes.none { it === s } && editable(ItemRef.Stroke(i)) && strokeHit(s, world, threshold)
                        }.map { strokesNow[it] }
                        val hitTexts = textsNow.filter {
                            it.id !in erasedTextIds && editable(ItemRef.Text(it.id)) &&
                                TextBounds.hit(context, it, viewNow.textLook(it.id), world, threshold)
                        }.map { it.id }
                        val hitMeasurements = measurementsNow.filter {
                            it.id !in erasedMeasurementIds && editable(ItemRef.Measure(it.id)) &&
                                PageRenderer.distanceToSegment(world, it.start, it.end) < threshold + it.width
                        }.map { it.id }
                        if (hitStrokes.isNotEmpty()) erasedStrokes = erasedStrokes + hitStrokes
                        if (hitTexts.isNotEmpty()) erasedTextIds = erasedTextIds + hitTexts
                        if (hitMeasurements.isNotEmpty()) erasedMeasurementIds = erasedMeasurementIds + hitMeasurements
                        val hitShapes = shapesNow.filter {
                            it.id !in erasedShapeIds && editable(ItemRef.Shape(it.id)) && it.hit(world, threshold)
                        }.map { it.id }
                        if (hitShapes.isNotEmpty()) erasedShapeIds = erasedShapeIds + hitShapes
                        if (hitStrokes.isNotEmpty() || hitTexts.isNotEmpty() || hitMeasurements.isNotEmpty() || hitShapes.isNotEmpty()) {
                            HapticUtil.performFadeOut(haptics)
                        }
                    }

                    fun commitErase() {
                        if (erasedStrokes.isNotEmpty() || erasedTextIds.isNotEmpty() || erasedMeasurementIds.isNotEmpty() || erasedShapeIds.isNotEmpty()) {
                            val ids = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<DrawStroke, Boolean>())
                            ids.addAll(erasedStrokes)
                            erase(ids, erasedTextIds, erasedMeasurementIds, erasedShapeIds)
                        }
                        erasedStrokes = emptyList()
                        erasedTextIds = emptySet()
                        erasedMeasurementIds = emptySet()
                        erasedShapeIds = emptySet()
                    }

                    fun addPoint(change: PointerInputChange, position: Offset) {
                        val world = viewport.toWorld(position)
                        currentStroke.add(world)
                        if (isStylus) {
                            currentStylusPoints.add(
                                StylusPoint(world, change.pressure.coerceIn(0f, 1f), 0f, 0f)
                            )
                        }
                    }

                    fun clearStroke() {
                        snapStart = null
                        snapEnd = null
                        currentStroke.clear()
                        currentStylusPoints.clear()
                        activeTool = null
                        eraserCursor = null
                    }

                    fun commitStroke() {
                        val points = currentStroke.toList()
                        val stylusPts = currentStylusPoints.toList()
                        val moved = travel > slop
                        val color = strokeColor
                        when (activeTool) {
                            ForkTool.PEN -> {
                                val pts = if (moved && points.size >= 2) points else
                                    listOf(downWorld, Offset(downWorld.x + 0.5f, downWorld.y + 0.5f))
                                addStroke(
                                    DrawStroke(
                                        pts,
                                        color,
                                        width = penWidthNow,
                                        style = penStyle,
                                        stylusPoints = if (isStylus && moved && stylusPts.size >= 2) stylusPts else null,
                                        isFromStylus = isStylus && moved
                                    )
                                )
                                if (!moved) HapticUtil.performClick(haptics)
                            }

                            ForkTool.LINE -> {
                                val a = snapStart ?: points.firstOrNull() ?: downWorld
                                val b = snapEnd ?: points.lastOrNull() ?: downWorld
                                val longEnough = (viewport.toScreen(b) - viewport.toScreen(a)).getDistance() > slop * 2
                                if (moved && longEnough) {
                                    // A plain (or arrow) line, no questions asked; tap it later to label it
                                    addLine(
                                        Measurement.of(
                                            id = System.currentTimeMillis(),
                                            start = a,
                                            end = b,
                                            color = color,
                                            width = arrowWidthNow / viewport.homeScale,
                                            labelSize = labelSize,
                                            kind = Measurement.KIND_LINE,
                                            arrow = lineArrowNow
                                        )
                                    )
                                    HapticUtil.performToggleOn(haptics)
                                } else {
                                    measurementTap(hitMeasurement(downWorld, slop * 1.5f / viewport.scale, Measurement.KIND_LINE)?.id)
                                    HapticUtil.performClick(haptics)
                                }
                            }

                            ForkTool.SHAPE -> if (moved && points.size >= 2 && viewport.isRotated &&
                                (shapeType == ShapeType.RECTANGLE || shapeType == ShapeType.TRIANGLE)
                            ) {
                                // On a turned canvas: keep the shape level with the screen, so it
                                // sits turned on the page
                                val a = viewport.toScreen(points.first())
                                val b = viewport.toScreen(points.last())
                                val w = abs(b.x - a.x) / viewport.scale
                                val h = abs(b.y - a.y) / viewport.scale
                                if (w > 0f && h > 0f) {
                                    val center = viewport.toWorld(Offset((a.x + b.x) / 2f, (a.y + b.y) / 2f))
                                    // A triangle dragged upward points down, as upstream draws it
                                    val flip = if (shapeType == ShapeType.TRIANGLE && b.y < a.y) 180f else 0f
                                    addShape(
                                        RotatedShape(
                                            id = System.currentTimeMillis(),
                                            type = shapeType.name,
                                            cx = center.x,
                                            cy = center.y,
                                            w = w,
                                            h = h,
                                            angle = -viewport.rotation + flip,
                                            argb = color.toArgb(),
                                            width = shapeWidthNow,
                                            filled = shapeFilledNow
                                        )
                                    )
                                }
                            } else if (moved && points.size >= 2) {
                                addStroke(
                                    DrawStroke(
                                        listOf(points.first(), points.last()),
                                        color,
                                        width = shapeWidthNow,
                                        shapeType = shapeType,
                                        isFilled = shapeFilledNow,
                                        stylusPoints = if (isStylus && stylusPts.size >= 2)
                                            listOf(stylusPts.first(), stylusPts.last()) else null,
                                        isFromStylus = isStylus
                                    )
                                )
                            }

                            ForkTool.MEASURE -> {
                                val a = snapStart ?: points.firstOrNull() ?: downWorld
                                val b = snapEnd ?: points.lastOrNull() ?: downWorld
                                val longEnough = (viewport.toScreen(b) - viewport.toScreen(a)).getDistance() > slop * 2
                                if (moved && longEnough) {
                                    measure(a, b, measureWidthNow / viewport.homeScale, labelSize)
                                    HapticUtil.performToggleOn(haptics)
                                } else {
                                    val hit = hitMeasurement(downWorld, slop * 1.5f / viewport.scale, Measurement.KIND_MEASURE)
                                    measurementTap(hit?.id)
                                    HapticUtil.performClick(haptics)
                                }
                            }

                            ForkTool.ERASER -> commitErase()

                            else -> {}
                        }
                        clearStroke()
                    }

                    // Move tool on the selected photo: its corner resizes it, the rest moves it
                    val selOutline = if (effectiveTool == ForkTool.HAND && selectionNow != null) outlineNow else null
                    val selRef = selectionNow
                    val geo = if (selOutline != null && selOutline.size == 4) selectionGeometry(selOutline) else null
                    // Handles have a touch area larger than they look; corners resize, the dot
                    // above turns, inside the box moves
                    val itemGrab = when {
                        geo == null || selRef == null -> null
                        selRef.canRotate && (geo.rotate - down.position).getDistance() <= touchReachPx -> GestureMode.ITEM_ROTATE
                        geo.corners.any { (it - down.position).getDistance() <= touchReachPx } -> GestureMode.ITEM_SCALE
                        insideQuad(geo.corners, down.position) -> GestureMode.ITEM_MOVE
                        else -> null
                    }
                    val pivot = geo?.let { viewport.toWorld(it.center) } ?: downWorld
                    var imageTransforming = false

                    // Measure tool on a measurement: an end dot moves that end (1 or 2), the line
                    // or its label moves all of it (0)
                    val grabKind = kindFor(effectiveTool)
                    val measureGrab: Pair<Measurement, Int>? = if (grabKind != null) {
                        val reach = handleRadiusPx * 1.8f
                        measurementsNow.asReversed().filter { it.kind == grabKind && editable(ItemRef.Measure(it.id)) }.firstNotNullOfOrNull { m ->
                            when {
                                (viewport.toScreen(m.start) - down.position).getDistance() <= reach -> m to 1
                                (viewport.toScreen(m.end) - down.position).getDistance() <= reach -> m to 2
                                else -> null
                            }
                        } ?: hitMeasurement(downWorld, slop * 1.5f / viewport.scale, grabKind)?.let { it to 0 }
                    } else null
                    var measureMoving = false

                    var mode = when {
                        effectiveTool == ForkTool.HAND -> GestureMode.HAND_PENDING
                        effectiveTool == ForkTool.TEXT -> GestureMode.TEXT_PENDING
                        measureGrab != null -> GestureMode.MEASURE_PENDING
                        else -> GestureMode.DRAW
                    }

                    if (mode == GestureMode.DRAW) {
                        clearStroke()
                        activeTool = effectiveTool
                        strokeIsStylus = isStylus
                        if (effectiveTool == ForkTool.LINE || effectiveTool == ForkTool.MEASURE) snapStart = snapTarget(down.position)
                        addPoint(down, down.position)
                        if (effectiveTool == ForkTool.ERASER) eraseAt(down.position)
                        down.consume()
                    }

                    while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.filter { it.pressed }
                        event.changes.firstOrNull()?.let { lastTime = it.uptimeMillis }
                        if (pressed.size > maxPointers) maxPointers = pressed.size

                        // A second finger turns any finger gesture into pinch-zoom. A stylus
                        // stroke keeps going: the extra touch is most likely a resting palm.
                        if (pressed.size >= 2 && mode != GestureMode.TRANSFORM && mode != GestureMode.IGNORE &&
                            !(mode == GestureMode.DRAW && isStylus)
                        ) {
                            if (mode == GestureMode.DRAW) {
                                erasedStrokes = emptyList()
                                erasedTextIds = emptySet()
                                erasedMeasurementIds = emptySet()
                                erasedShapeIds = emptySet()
                                clearStroke()
                                hapticJob?.cancel()
                                if (drawingNotified) drawingChange(false)
                                drawingNotified = false
                            }
                            draggingTextId = null
                            textDragDelta = Offset.Zero
                            if (imageTransforming) {
                                itemEnd()
                                imageTransforming = false
                            }
                            if (measureMoving) {
                                measureMoveEnd()
                                measureMoving = false
                            }
                            viewport.beginGesture()
                            mode = GestureMode.TRANSFORM
                        }

                        if (pressed.isEmpty()) break

                        when (mode) {
                            GestureMode.TRANSFORM -> {
                                val zoom = event.calculateZoom()
                                val pan = event.calculatePan()
                                val twist = event.calculateRotation()
                                val centroid = event.calculateCentroid(useCurrent = true)
                                if (centroid != Offset.Unspecified) {
                                    viewport.transform(centroid, pan, zoom, twist)
                                }
                                transformTravel += pan.getDistance() +
                                    abs(1f - zoom) * event.calculateCentroidSize(useCurrent = true)
                                event.changes.forEach { it.consume() }
                            }

                            GestureMode.PAN -> {
                                val c = event.changes.firstOrNull { it.id == primaryId } ?: pressed.first()
                                viewport.panBy(c.positionChange())
                                c.consume()
                            }

                            GestureMode.MEASURE_PENDING, GestureMode.MEASURE_MOVE -> {
                                val c = event.changes.firstOrNull { it.id == primaryId } ?: pressed.first()
                                travel += c.positionChange().getDistance()
                                val grab = measureGrab
                                if (mode == GestureMode.MEASURE_PENDING && travel > slop * 0.5f && grab != null) {
                                    if (measureMoveStart(grab.first.id)) {
                                        measureMoving = true
                                        mode = GestureMode.MEASURE_MOVE
                                        HapticUtil.performToggleOn(haptics)
                                    }
                                }
                                if (mode == GestureMode.MEASURE_MOVE && grab != null) {
                                    val d = viewport.toWorld(c.position) - downWorld
                                    val m0 = grab.first
                                    // A dragged end snaps onto another line's end or a corner
                                    val endScreen = viewport.toScreen((if (grab.second == 1) m0.start else m0.end) + d)
                                    val snap = if (grab.second == 0) null else snapTarget(endScreen, except = m0.id)
                                    snapEnd = snap
                                    measureMove(
                                        when (grab.second) {
                                            1 -> (snap ?: (m0.start + d)).let { m0.copy(x1 = it.x, y1 = it.y) }
                                            2 -> (snap ?: (m0.end + d)).let { m0.copy(x2 = it.x, y2 = it.y) }
                                            else -> m0.copy(x1 = m0.x1 + d.x, y1 = m0.y1 + d.y, x2 = m0.x2 + d.x, y2 = m0.y2 + d.y)
                                        }
                                    )
                                }
                                c.consume()
                            }

                            GestureMode.HAND_PENDING -> {
                                val c = event.changes.firstOrNull { it.id == primaryId } ?: pressed.first()
                                val delta = c.positionChange()
                                travel += delta.getDistance()
                                if (travel > slop) {
                                    mode = if (itemGrab != null && itemStart()) {
                                        imageTransforming = true
                                        HapticUtil.performToggleOn(haptics)
                                        itemGrab
                                    } else {
                                        viewport.panBy(c.position - down.position)
                                        GestureMode.PAN
                                    }
                                }
                                c.consume()
                            }

                            GestureMode.ITEM_MOVE, GestureMode.ITEM_SCALE, GestureMode.ITEM_ROTATE -> {
                                val c = event.changes.firstOrNull { it.id == primaryId } ?: pressed.first()
                                val pw = viewport.toWorld(c.position)
                                when (mode) {
                                    GestureMode.ITEM_MOVE -> itemTransform(Similarity(pivot, translate = pw - downWorld))
                                    GestureMode.ITEM_SCALE -> {
                                        val from = (downWorld - pivot).getDistance().coerceAtLeast(0.001f)
                                        val s = ((pw - pivot).getDistance() / from).coerceIn(0.05f, 20f)
                                        itemTransform(Similarity(pivot, scale = s))
                                    }
                                    else -> {
                                        val a0 = kotlin.math.atan2(downWorld.y - pivot.y, downWorld.x - pivot.x)
                                        val a1 = kotlin.math.atan2(pw.y - pivot.y, pw.x - pivot.x)
                                        var deg = Math.toDegrees((a1 - a0).toDouble()).toFloat()
                                        // Snap to 45 degree steps when close
                                        val snapped = Math.round(deg / 45f) * 45f
                                        if (abs(deg - snapped) < 4f) deg = snapped
                                        itemTransform(Similarity(pivot, rotate = deg))
                                    }
                                }
                                c.consume()
                            }

                            GestureMode.TEXT_PENDING, GestureMode.TEXT_DRAG -> {
                                val c = event.changes.firstOrNull { it.id == primaryId } ?: pressed.first()
                                val delta = c.positionChange()
                                travel += delta.getDistance()
                                if (mode == GestureMode.TEXT_PENDING && travel > slop) {
                                    if (textHit != null) {
                                        mode = GestureMode.TEXT_DRAG
                                        draggingTextId = textHit.id
                                        textDragDelta = Offset.Zero
                                        HapticUtil.performToggleOn(haptics)
                                    } else {
                                        mode = GestureMode.PAN
                                    }
                                }
                                when (mode) {
                                    GestureMode.TEXT_DRAG -> textDragDelta += viewport.toWorldDelta(delta)
                                    GestureMode.PAN -> viewport.panBy(delta)
                                    else -> {}
                                }
                                c.consume()
                            }

                            GestureMode.DRAW -> {
                                val c = event.changes.firstOrNull { it.id == primaryId }
                                if (c == null || !c.pressed) {
                                    // The stylus lifted while a palm is still down: finish the stroke
                                    c?.let { addPoint(it, it.position) }
                                    commitStroke()
                                    hapticJob?.cancel()
                                    if (drawingNotified) drawingChange(false)
                                    drawingNotified = false
                                    mode = GestureMode.IGNORE
                                } else {
                                    c.historical.forEach { h -> addPoint(c, h.position) }
                                    addPoint(c, c.position)
                                    if (activeTool == ForkTool.LINE || activeTool == ForkTool.MEASURE) snapEnd = snapTarget(c.position)
                                    travel += c.positionChange().getDistance()
                                    if (!drawingNotified && travel > slop) {
                                        drawingNotified = true
                                        drawingChange(true)
                                    }
                                    if (activeTool == ForkTool.ERASER) eraseAt(c.position)

                                    // Speed-dependent texture haptics while inking
                                    val dt = (c.uptimeMillis - lastSpeedTime).coerceAtLeast(1L)
                                    val dist = (c.position - lastSpeedPos).getDistance()
                                    speed = speed * 0.6f + (dist / dt * 1000f) * 0.4f
                                    lastSpeedTime = c.uptimeMillis
                                    lastSpeedPos = c.position
                                    if (activeTool == ForkTool.PEN && hapticJob == null && drawingNotified) {
                                        hapticJob = scope.launch {
                                            while (isActive) {
                                                val sp = speed
                                                if (sp < 60f) {
                                                    delay(180L)
                                                    continue
                                                }
                                                val t = (440f * (1f - (sp.coerceAtMost(300f) / 300f))).toLong() + 10L
                                                HapticUtil.performLightTick(haptics)
                                                delay(max(20L, t))
                                            }
                                        }
                                    }
                                    c.consume()
                                }
                            }

                            GestureMode.IGNORE -> event.changes.forEach { it.consume() }
                        }
                    }

                    // Gesture finished: every pointer is up
                    hapticJob?.cancel()
                    when (mode) {
                        GestureMode.DRAW -> commitStroke()
                        GestureMode.TEXT_PENDING -> {
                            textTap(downWorld, textHit?.id)
                            HapticUtil.performClick(haptics)
                        }

                        GestureMode.MEASURE_PENDING -> {
                            // A tap on a measurement edits it
                            measurementTap(measureGrab?.first?.id)
                            HapticUtil.performClick(haptics)
                        }

                        GestureMode.MEASURE_MOVE -> if (measureMoving) {
                            measureMoveEnd()
                            measureMoving = false
                            snapEnd = null
                        }

                        GestureMode.HAND_PENDING -> {
                            // A tap with the move tool selects what is under it (or clears it)
                            val hit = PageRenderer.hitItem(context, pageNow(), downWorld, slop / viewport.scale, viewport.rotation, labelLayoutNow, editable)
                            if (hit != selectionNow) HapticUtil.performClick(haptics)
                            select(hit)
                        }

                        GestureMode.ITEM_MOVE, GestureMode.ITEM_SCALE, GestureMode.ITEM_ROTATE -> if (imageTransforming) {
                            itemEnd()
                            imageTransforming = false
                        }

                        GestureMode.TEXT_DRAG -> {
                            val id = draggingTextId
                            val item = textsNow.firstOrNull { it.id == id }
                            if (item != null && textDragDelta != Offset.Zero) {
                                moveText(item.id, item.x + textDragDelta.x, item.y + textDragDelta.y)
                            }
                            draggingTextId = null
                            textDragDelta = Offset.Zero
                        }

                        GestureMode.TRANSFORM -> {
                            val quick = lastTime - startTime < MULTI_FINGER_TAP_TIMEOUT_MS
                            if (fingerGestures && quick && transformTravel < slop * 2) {
                                when (maxPointers) {
                                    2 -> {
                                        undo()
                                        HapticUtil.performClick(haptics)
                                    }

                                    3 -> {
                                        redo()
                                        HapticUtil.performClick(haptics)
                                    }
                                }
                            }
                        }

                        else -> {}
                    }
                    if (drawingNotified) drawingChange(false)
                    eraserCursor = null
                }
            }
    ) {
        val scale = viewport.scale
        val offsetX = viewport.offsetX
        val offsetY = viewport.offsetY

        val rotation = viewport.rotation

        // Everything on the page is drawn in the page's (possibly turned) frame:
        // screen = rotate(world * scale, rotation) + offset
        withTransform({
            translate(offsetX, offsetY)
            rotate(rotation, Offset.Zero)
        }) {
            // Background pattern over the part of the page that is on screen
            val corners = listOf(Offset.Zero, Offset(size.width, 0f), Offset(0f, size.height), Offset(size.width, size.height))
                .map { c ->
                    val r = Math.toRadians(-rotation.toDouble())
                    val dx = c.x - offsetX
                    val dy = c.y - offsetY
                    Offset((dx * kotlin.math.cos(r) - dy * kotlin.math.sin(r)).toFloat(), (dx * kotlin.math.sin(r) + dy * kotlin.math.cos(r)).toFloat())
                }
            val minX = corners.minOf { it.x }
            val minY = corners.minOf { it.y }
            val maxX = corners.maxOf { it.x }
            val maxY = corners.maxOf { it.y }
            translate(minX, minY) {
                BackgroundDrawer.drawBackgroundOnCompose(this, canvasBackground, maxX - minX, maxY - minY, scale, -minX, -minY)
            }

            fun screen(p: Offset) = Offset(p.x * scale, p.y * scale)

            val hidden = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<DrawStroke, Boolean>())
            hidden.addAll(erasedStrokes)
            drawPage(
                context = context,
                strokes = view.strokes,
                texts = view.texts,
                measurements = view.measurements,
                images = view.images,
                bitmaps = bitmaps,
                scale = scale,
                offsetX = 0f,
                offsetY = 0f,
                hiddenStrokes = hidden,
                hiddenTextIds = erasedTextIds,
                hiddenMeasurementIds = erasedMeasurementIds,
                draggingTextId = draggingTextId,
                textDragDelta = textDragDelta,
                shapes = view.shapes,
                hiddenShapeIds = erasedShapeIds,
                viewRotation = rotation,
                labelLayout = labelLayout,
                textLooks = view.textLooks
            )

            // A measurement waiting for its value in the dialog
            pendingMeasurement?.let { m ->
                val place = PageRenderer.labelCandidates(context, m, labelSize, rotation).firstOrNull()
                drawMeasurement(context, m, screen(m.start), screen(m.end), scale, labelSize, place, ::screen)
            }

            // Measure / line tool: a dot on each end of its items shows where to grab to move it
            val dotKind = kindFor(currentTool)
            if (dotKind != null) {
                val r = handleRadiusPx * 0.42f
                view.measurements.filter { it.kind == dotKind && canEdit(ItemRef.Measure(it.id)) }.forEach { m ->
                    listOf(m.start, m.end).forEach { p ->
                        val c = screen(p)
                        drawCircle(Color.Black.copy(alpha = 0.3f), r + onePx, c)
                        drawCircle(Color.White, r, c)
                        drawCircle(m.color, r * 0.55f, c)
                    }
                }
            }

            // Live preview of the stroke being drawn
            when (activeTool) {
                ForkTool.PEN -> if (currentStroke.size >= 2) {
                    if (strokeIsStylus && currentStylusPoints.size >= 2) {
                        drawPressureSensitiveStroke(
                            currentStylusPoints.map { it.copy(offset = screen(it.offset)) },
                            currentColor,
                            penWidth * scale,
                            currentPenStyle
                        )
                    } else {
                        drawScribbleStroke(
                            currentStroke.map(::screen),
                            currentColor,
                            penWidth * scale,
                            currentPenStyle
                        )
                    }
                }

                ForkTool.LINE, ForkTool.MEASURE -> if (currentStroke.size >= 2) {
                    val a = snapStart ?: currentStroke.first()
                    val b = snapEnd ?: currentStroke.last()
                    val preview = if (activeTool == ForkTool.LINE) {
                        Measurement.of(0L, a, b, color = currentColor, width = arrowWidth / viewport.homeScale, kind = Measurement.KIND_LINE, arrow = lineArrow)
                    } else {
                        Measurement.of(0L, a, b, color = currentColor, width = measureWidth / viewport.homeScale)
                    }
                    drawMeasurement(context, preview, screen(a), screen(b), scale, labelSize, null, ::screen)
                }

                else -> {}
            }

            // A ring where an end snapped onto another line's end or a corner
            listOfNotNull(snapStart, snapEnd).forEach { p ->
                val c = screen(p)
                drawCircle(Color.Black.copy(alpha = 0.35f), handleRadiusPx * 0.75f, c, style = Stroke(width = onePx * 4f))
                drawCircle(Color.White, handleRadiusPx * 0.75f, c, style = Stroke(width = onePx * 2f))
            }
        }

        // Shapes are drawn level with the screen, so on a turned canvas they come out turned
        if (activeTool == ForkTool.SHAPE && currentStroke.size >= 2) with(StrokeDrawer) {
            drawShape(
                viewport.toScreen(currentStroke.first()),
                viewport.toScreen(currentStroke.last()),
                currentShapeType,
                currentColor,
                shapeWidth * scale,
                shapeFilled
            )
        }

        // Selected item: a dashed box with breathing room, square handles on the corners to
        // resize and, for things that can turn, a round turn handle above it. Drawn on screen at
        // a fixed size, with a dark halo so it reads on any photo.
        val selO = selectionOutline
        if (selection != null && selO != null && selO.size == 4) {
            val geo = selectionGeometry(selO)
            val box = androidx.compose.ui.graphics.Path().apply {
                moveTo(geo.corners[0].x, geo.corners[0].y)
                for (i in 1..3) lineTo(geo.corners[i].x, geo.corners[i].y)
                close()
            }
            val halo = Color.Black.copy(alpha = 0.35f)
            drawPath(box, halo, style = Stroke(width = onePx * 3.5f))
            drawPath(
                box,
                Color.White,
                style = Stroke(width = onePx * 1.5f, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(onePx * 6f, onePx * 4f)))
            )
            if (selection.canRotate) {
                drawLine(halo, geo.topMid, geo.rotate, onePx * 3.5f)
                drawLine(Color.White, geo.topMid, geo.rotate, onePx * 1.5f)
                drawCircle(halo, rotateRadiusPx + onePx * 1.5f, geo.rotate)
                drawCircle(Color.White, rotateRadiusPx, geo.rotate)
                // A turning arrow
                val r = rotateRadiusPx * 0.5f
                drawArc(
                    color = selectionColor,
                    startAngle = -60f,
                    sweepAngle = 280f,
                    useCenter = false,
                    topLeft = Offset(geo.rotate.x - r, geo.rotate.y - r),
                    size = Size(r * 2f, r * 2f),
                    style = Stroke(width = onePx * 2f, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                )
                val tip = Offset(
                    geo.rotate.x + r * kotlin.math.cos(Math.toRadians(-60.0)).toFloat(),
                    geo.rotate.y + r * kotlin.math.sin(Math.toRadians(-60.0)).toFloat()
                )
                val head = androidx.compose.ui.graphics.Path().apply {
                    moveTo(tip.x + onePx * 4f, tip.y - onePx * 1f)
                    lineTo(tip.x - onePx * 1f, tip.y - onePx * 4.5f)
                    lineTo(tip.x - onePx * 0.5f, tip.y + onePx * 2.5f)
                    close()
                }
                drawPath(head, selectionColor)
            }
            geo.corners.forEach { c ->
                val tl = Offset(c.x - cornerHalfPx, c.y - cornerHalfPx)
                val sz = Size(cornerHalfPx * 2f, cornerHalfPx * 2f)
                val radius = androidx.compose.ui.geometry.CornerRadius(onePx * 3f)
                drawRoundRect(halo, Offset(tl.x - onePx, tl.y - onePx), Size(sz.width + onePx * 2f, sz.height + onePx * 2f), androidx.compose.ui.geometry.CornerRadius(onePx * 4f))
                drawRoundRect(Color.White, tl, sz, radius)
                drawRoundRect(selectionColor, tl, sz, radius, style = Stroke(width = onePx * 2f))
            }
        }

        // Eraser cursor: a neutral ring that is visible on any background
        eraserCursor?.let { center ->
            drawCircle(color = Color.Gray.copy(alpha = 0.18f), radius = eraserRadiusPx, center = center)
            drawCircle(
                color = Color.White.copy(alpha = 0.9f),
                radius = eraserRadiusPx,
                center = center,
                style = Stroke(width = 3f)
            )
            drawCircle(
                color = Color.Black.copy(alpha = 0.55f),
                radius = eraserRadiusPx,
                center = center,
                style = Stroke(width = 1.5f)
            )
        }
    }
}
