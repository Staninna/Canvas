package com.sameerasw.canvas.fork.ui

import android.content.ClipData
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.material3.IconButton
import com.sameerasw.canvas.fork.projects.ItemRef
import com.sameerasw.canvas.fork.projects.canEdit
import com.sameerasw.canvas.fork.projects.countOn
import com.sameerasw.canvas.fork.projects.renderView
import com.sameerasw.canvas.fork.ui.chrome.LayersSheet
import com.sameerasw.canvas.fork.ui.chrome.layerName
import kotlinx.coroutines.flow.drop
import com.sameerasw.canvas.fork.ui.safeLaunch
import androidx.compose.material3.Surface
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.sameerasw.canvas.CanvasViewModel
import com.sameerasw.canvas.R
import com.sameerasw.canvas.fork.settings.ForkSettingsActivity
import com.sameerasw.canvas.fork.ForkSettings
import com.sameerasw.canvas.data.TextItem
import com.sameerasw.canvas.model.PenStyle
import com.sameerasw.canvas.model.ShapeType
import com.sameerasw.canvas.fork.editor.EditorViewModel
import com.sameerasw.canvas.fork.projects.MeasureFormat
import com.sameerasw.canvas.fork.projects.MeasureUnit
import com.sameerasw.canvas.fork.projects.Measurement
import com.sameerasw.canvas.fork.projects.PhotoStore
import com.sameerasw.canvas.fork.projects.toUpstreamModel
import com.sameerasw.canvas.fork.ui.dialogs.MeasurementDialog
import com.sameerasw.canvas.fork.ui.dialogs.LineLabelDialog
import com.sameerasw.canvas.util.CanvasSharingHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.sameerasw.canvas.ui.components.NotesRolePanel
import com.sameerasw.canvas.fork.ui.chrome.CanvasTopBar
import com.sameerasw.canvas.fork.ui.chrome.SelectionBar
import com.sameerasw.canvas.fork.ui.chrome.DockTools
import com.sameerasw.canvas.fork.ui.chrome.ToolDock
import com.sameerasw.canvas.fork.ui.chrome.TEXT_MAX
import com.sameerasw.canvas.fork.ui.chrome.TEXT_MIN
import com.sameerasw.canvas.fork.ui.chrome.ToolOptionsPanel
import com.sameerasw.canvas.fork.ui.dialogs.ForkTextInputDialog
import com.sameerasw.canvas.fork.projects.TextLook
import com.sameerasw.canvas.util.GsonProvider
import com.sameerasw.canvas.fork.projects.textLook
import com.sameerasw.canvas.fork.ui.dialogs.ForkTextOptionsDialog
import com.sameerasw.canvas.ui.components.sheets.AboutBottomSheet
import com.sameerasw.canvas.ui.drawing.BitmapStorageHelper
import com.sameerasw.canvas.ui.modifiers.BlurDirection
import com.sameerasw.canvas.ui.modifiers.progressiveBlur
import com.sameerasw.canvas.fork.ui.theme.isAppInDarkTheme
import com.sameerasw.canvas.utils.HapticUtil
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The page editor: one page of a project, its photos and everything drawn on it.
 * [viewModel] (upstream's) still supplies blur and notes-role state; the page itself is in [editor].
 */
@Composable
fun CanvasApp(
    viewModel: CanvasViewModel,
    editor: EditorViewModel,
    onBack: () -> Unit,
    onRequestNotesRole: () -> Unit,
    onLaunchContentCapture: () -> Unit
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val viewport = rememberCanvasViewportState()

    // Document
    val strokes by editor.strokes.collectAsState()
    val texts by editor.texts.collectAsState()
    val measurements by editor.measurements.collectAsState()
    val shapes by editor.shapes.collectAsState()
    val images by editor.images.collectAsState()
    // The move tool's selection lives in the editor, so edits and undo keep it consistent
    val selection by editor.selection.collectAsState()
    val selectionOutline = remember(selection, strokes, texts, measurements, shapes, images) {
        selection?.let { PageRenderer.outlineOf(context, editor.currentContent(), it) }
    }
    // Layers: what is drawn (visible layers, in order) and what may be touched
    val layerMeta by editor.layerMeta.collectAsState()
    val activeLayer by editor.activeLayer.collectAsState()
    val pageContent = remember(strokes, texts, measurements, shapes, images, layerMeta) { editor.currentContent() }
    val pageView = remember(pageContent) { pageContent.renderView() }
    var showLayers by remember { mutableStateOf(false) }
    val canUndo by editor.canUndo.collectAsState()
    val editCount by editor.editCount.collectAsState()
    var undoSnackStep by remember { mutableStateOf<Int?>(null) }
    // Any later edit makes an "Undo" snackbar stale: take it away
    LaunchedEffect(editCount) {
        val step = undoSnackStep ?: return@LaunchedEffect
        if (editCount != step) {
            undoSnackStep = null
            snackbar.currentSnackbarData?.takeIf { it.visuals.actionLabel != null }?.dismiss()
        }
    }
    val canRedo by editor.canRedo.collectAsState()
    val isBlurEnabled by viewModel.isBlurEnabled.collectAsState()

    // Notes role
    val stylusMode by viewModel.stylusMode.collectAsState()
    val launchedFromLockScreen by viewModel.launchedFromLockScreen.collectAsState()
    val isFloatingWindow by viewModel.isFloatingWindow.collectAsState()
    val isNotesRoleHeld by viewModel.isNotesRoleHeld.collectAsState()

    // Settings
    val canvasBackground by ForkSettings.canvasBackground.collectAsState()
    val autoHideUi by ForkSettings.autoHideUi.collectAsState()
    val fingerGestures by ForkSettings.fingerGestures.collectAsState()
    val defaultUnit by ForkSettings.measureUnit.collectAsState()

    // Tools (survive rotation)
    val dark = isAppInDarkTheme()
    var currentTool by rememberSaveable { mutableStateOf(if (images.isNotEmpty()) ForkTool.MEASURE else ForkTool.PEN) }
    // A tool that is no longer in the dock (restored from an older session) falls back to the pen
    if (currentTool !in DockTools) currentTool = ForkTool.PEN
    var colorArgb by rememberSaveable { mutableStateOf(if (dark) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()) }
    val currentColor = Color(colorArgb)
    var penStyle by rememberSaveable { mutableStateOf(PenStyle.NORMAL) }
    var penWidth by rememberSaveable { mutableFloatStateOf(4f) }
    var arrowWidth by rememberSaveable { mutableFloatStateOf(5f) }
    var lineArrow by rememberSaveable { mutableStateOf(false) }
    var labellingLineId by remember { mutableStateOf<Long?>(null) }
    var shapeType by rememberSaveable { mutableStateOf(ShapeType.RECTANGLE) }
    var shapeWidth by rememberSaveable { mutableFloatStateOf(5f) }
    var shapeFilled by rememberSaveable { mutableStateOf(false) }
    // How big new text looks on screen when added (dp at the current zoom)
    var textSize by rememberSaveable { mutableFloatStateOf(32f) }
    var eraserSize by rememberSaveable { mutableFloatStateOf(24f) }
    var measureWidth by rememberSaveable { mutableFloatStateOf(3f) }
    // Measurements default to a bold red that reads on fabric and paper alike
    var measureColorArgb by rememberSaveable { mutableStateOf(0xFFE53935.toInt()) }
    val measureColor = Color(measureColorArgb)

    // Default ink follows the theme, so it never disappears into the background
    LaunchedEffect(dark) {
        if (dark && colorArgb == 0xFF000000.toInt()) colorArgb = 0xFFFFFFFF.toInt()
        if (!dark && colorArgb == 0xFFFFFFFF.toInt()) colorArgb = 0xFF000000.toInt()
    }

    // UI state
    var optionsOpen by rememberSaveable { mutableStateOf(false) }
    var isDrawing by remember { mutableStateOf(false) }
    var sharing by remember { mutableStateOf(false) }
    var showClearConfirm by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    var showTextDialog by remember { mutableStateOf(false) }
    var showTextOptions by remember { mutableStateOf(false) }
    var pendingTextPosition by remember { mutableStateOf(Offset.Zero) }
    var pendingTextValue by remember { mutableStateOf("") }
    var pendingTextLook by remember { mutableStateOf(TextLook()) }
    // The size in the text dialog, as it looks on screen now (dp); only a moved slider resizes
    var pendingTextSizeDp by remember { mutableFloatStateOf(32f) }
    var pendingTextSizeChanged by remember { mutableStateOf(false) }
    // New text takes the font and style used last (kept as JSON so it survives a restart)
    var lastTextLookJson by rememberSaveable { mutableStateOf("") }
    fun lastTextLook(): TextLook = runCatching {
        GsonProvider.create().fromJson(lastTextLookJson, TextLook::class.java)?.sanitized()
    }.getOrNull() ?: TextLook()
    fun onScreenDp(pageSize: Float) = pageSize * viewport.scale / density.density
    var selectedTextId by remember { mutableStateOf<Long?>(null) }
    var canvasViewSize by remember { mutableStateOf(IntSize(1, 1)) }
    var fittedTo by remember { mutableStateOf<Set<Long>?>(null) }
    var pendingMeasurement by remember { mutableStateOf<Measurement?>(null) }
    var editingMeasurementId by remember { mutableStateOf<Long?>(null) }
    val importingPhoto by editor.importingPhoto.collectAsState()
    val photoImportFailed by editor.photoImportFailed.collectAsState()

    BackHandler(enabled = optionsOpen) { optionsOpen = false }
    BackHandler(enabled = !optionsOpen) { onBack() }

    fun message(text: String, undoable: Boolean = false, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
        val stepAtMessage = editor.editCount.value
        undoSnackStep = if (undoable) stepAtMessage else null
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val result = snackbar.showSnackbar(
                message = text,
                actionLabel = if (undoable) context.getString(R.string.action_undo) else actionLabel,
                duration = SnackbarDuration.Short
            )
            if (result != SnackbarResult.ActionPerformed) return@launch
            // Undo only the change this message announced, not something done after it
            if (undoable) {
                if (editor.editCount.value == stepAtMessage) editor.undo()
            } else {
                onAction?.invoke()
            }
        }
    }

    // Photos open fitted between the toolbars; that view is also where "reset zoom" goes. When a
    // photo is added or removed, the view glides to show them all again (moving one does not).
    val statusTopPx = with(density) { WindowInsets.statusBars.asPaddingValues().calculateTopPadding().toPx() }
    val navBottomPx = with(density) { WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding().toPx() }
    val imageIds = remember(images) { images.map { it.id }.toSet() }
    LaunchedEffect(imageIds, canvasViewSize) {
        if (imageIds == fittedTo || canvasViewSize.width <= 1) return@LaunchedEffect
        val firstFit = fittedTo == null
        fittedTo = imageIds
        val bounds = PageRenderer.imageBounds(images) ?: return@LaunchedEffect
        with(density) {
            viewport.fitHome(
                worldW = bounds.width,
                worldH = bounds.height,
                viewW = canvasViewSize.width.toFloat(),
                viewH = canvasViewSize.height.toFloat(),
                top = statusTopPx + 72.dp.toPx(),
                bottom = navBottomPx + 92.dp.toPx(),
                side = 12.dp.toPx(),
                left = bounds.left,
                worldTop = bounds.top,
                jump = firstFit
            )
        }
        if (!firstFit) viewport.animateReset()
    }
    // A removed photo cannot stay selected; selection only makes sense with the move tool
    LaunchedEffect(currentTool) { if (currentTool != ForkTool.HAND) editor.select(null) }

    // Photos for this page: from the camera or the photo picker (several at once), copied into
    // app storage and placed beside what is already there
    var cameraTarget by rememberSaveable { mutableStateOf<String?>(null) }
    fun usePhotos(uris: List<Uri>) {
        if (uris.isEmpty()) return
        editor.importPhotos(uris)
        currentTool = ForkTool.MEASURE
    }
    // Something was not added because the layer being drawn on is hidden or locked
    LaunchedEffect(editor) {
        editor.drawBlocked.drop(1).collect {
            message(
                context.getString(R.string.msg_layer_blocked),
                actionLabel = context.getString(R.string.action_layers),
                onAction = { editor.select(null); showLayers = true }
            )
        }
    }

    val unreadable by editor.unreadable.collectAsState()
    LaunchedEffect(unreadable) {
        if (unreadable) message(context.getString(R.string.msg_page_unreadable))
    }
    LaunchedEffect(photoImportFailed) {
        if (photoImportFailed) {
            message(context.getString(R.string.msg_photo_failed))
            editor.clearPhotoImportFailed()
        }
    }
    val takePhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val target = cameraTarget
        cameraTarget = null
        if (ok && target != null) usePhotos(listOf(Uri.parse(target)))
    }
    val pickPhotos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_PICK)) { uris ->
        usePhotos(uris)
    }
    fun launchCamera() {
        try {
            val target = PhotoStore.newCameraTarget(context)
            cameraTarget = target.toString()
            takePhoto.launch(target)
        } catch (_: Exception) {
            message(context.getString(R.string.msg_no_camera))
        }
    }

    val exportFile = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            // Upstream's format holds one background photo: the first one, at the origin
            val firstUri = images.firstOrNull()?.let { PhotoStore.uriString(context, it.file) }
            val ok = try {
                CanvasSharingHelper.exportCanvas(context, editor.currentContent().toUpstreamModel(firstUri), uri)
                true
            } catch (e: Exception) {
                false
            }
            message(context.getString(if (ok) R.string.msg_canvas_exported else R.string.msg_export_failed))
        }
    }

    val pageBackground = MaterialTheme.colorScheme.background
    fun share() {
        // What you see is what you share: hidden layers stay out
        val content = editor.currentContent().renderView()
        if (content.isEmpty && content.images.isEmpty()) {
            message(context.getString(R.string.msg_nothing_to_export))
            return
        }
        sharing = true
        scope.launch {
            try {
                val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                val bmp = withContext(Dispatchers.Default) {
                    // Decode each photo only as large as it ends up in the shared image
                    val bounds = PageRenderer.contentBounds(context, content)
                    val renderScale = if (bounds == null) 1f
                    else minOf(1f, SHARE_MAX_SIDE / maxOf(bounds.width, bounds.height, 1f))
                    val bitmaps = HashMap<String, Bitmap>()
                    try {
                        content.images.groupBy { it.file }.forEach { (f, placed) ->
                            val side = (placed.maxOf { maxOf(it.w, it.h) } * renderScale).toInt().coerceAtLeast(64)
                            PhotoStore.decode(context, f, side)?.let { bitmaps[f] = it }
                        }
                        PageRenderer.renderPage(
                            context = context,
                            content = content,
                            bitmaps = bitmaps,
                            maxSide = SHARE_MAX_SIDE.toInt(),
                            background = pageBackground
                        )
                    } catch (e: OutOfMemoryError) {
                        null
                    } catch (e: Exception) {
                        null
                    } finally {
                        bitmaps.values.forEach { it.recycle() }
                    }
                }
                val uri = bmp?.let {
                    BitmapStorageHelper.saveBitmapToCacheAndGetUri(
                        context, it, "canvas_page_$ts.png", Bitmap.CompressFormat.PNG
                    )
                }
                if (uri == null) {
                    message(context.getString(if (bmp == null) R.string.msg_nothing_to_export else R.string.msg_export_failed))
                } else {
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "image/png"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        clipData = ClipData.newRawUri(null, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(Intent.createChooser(send, context.getString(R.string.action_share)))
                }
            } finally {
                sharing = false
            }
        }
    }

    // Toolbars fade away while a stroke is being drawn
    val chromeAlpha by animateFloatAsState(
        targetValue = if (autoHideUi && isDrawing) 0f else 1f,
        animationSpec = tween(durationMillis = if (isDrawing) 140 else 320, delayMillis = if (isDrawing) 0 else 120),
        label = "chrome_alpha"
    )

    val statusBarHeightPx = with(density) {
        WindowInsets.statusBars.asPaddingValues().calculateTopPadding().toPx()
    }
    val bottomBlurHeightPx = with(density) { 140.dp.toPx() }
    val eraserRadiusPx = with(density) { eraserSize.dp.toPx() }

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .progressiveBlur(
                    blurRadius = if (isBlurEnabled) 40f else 0f,
                    height = statusBarHeightPx * 1.5f,
                    direction = BlurDirection.TOP
                )
                .progressiveBlur(
                    blurRadius = if (isBlurEnabled) 20f else 0f,
                    height = bottomBlurHeightPx,
                    direction = BlurDirection.BOTTOM
                )
        ) {
            CanvasSurface(
                viewport = viewport,
                currentTool = currentTool,
                strokes = strokes,
                texts = texts,
                measurements = measurements.filterNot { it.id == editingMeasurementId },
                view = if (editingMeasurementId == null) pageView
                else pageView.copy(measurements = pageView.measurements.filterNot { it.id == editingMeasurementId }),
                canEdit = { pageContent.canEdit(it) },
                shapes = shapes,
                pendingMeasurement = pendingMeasurement
                    ?: measurements.firstOrNull { it.id == editingMeasurementId },
                penWidth = penWidth,
                currentColor = if (currentTool == ForkTool.MEASURE) measureColor else currentColor,
                currentPenStyle = penStyle,
                currentShapeType = shapeType,
                arrowWidth = arrowWidth,
                lineArrow = lineArrow,
                shapeWidth = shapeWidth,
                shapeFilled = shapeFilled,
                eraserRadiusPx = eraserRadiusPx,
                measureWidth = measureWidth,
                measureLabelSizePx = with(density) { 15.dp.toPx() },
                canvasBackground = canvasBackground,
                fingerGesturesEnabled = fingerGestures,
                images = images,
                selection = selection,
                selectionOutline = selectionOutline,
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged { canvasViewSize = it },
                onSelect = { editor.select(it) },
                onSelectionTransformStart = { editor.beginItemTransform() },
                onSelectionTransform = { editor.updateItemTransform(it) },
                onSelectionTransformEnd = { editor.endItemTransform() },
                onAddStroke = { editor.addStroke(it) },
                onErase = { erased, textIds, measurementIds, shapeIds -> editor.erase(erased, textIds, measurementIds, shapeIds) },
                onAddShape = { editor.addShape(it) },
                onMeasure = { start, end, width, labelSize ->
                    if (editor.canAddToActive()) pendingMeasurement = Measurement.of(
                        id = System.currentTimeMillis(),
                        start = start,
                        end = end,
                        unit = defaultUnit.key,
                        color = measureColor,
                        width = width,
                        labelSize = labelSize
                    )
                },
                onMeasurementMoveStart = { editor.beginMeasurementMove(it) },
                onMeasurementMove = { editor.updateMeasurementMove(it) },
                onMeasurementMoveEnd = { editor.endMeasurementMove() },
                onAddLine = { editor.addMeasurement(it) },
                onMeasurementTap = { id ->
                    val tapped = measurements.firstOrNull { it.id == id }
                    if (tapped != null && tapped.isLine) labellingLineId = tapped.id
                    else if (id != null) editingMeasurementId = id
                    else message(context.getString(R.string.msg_measure_hint))
                },
                onTextTap = { world, hitId ->
                    if (hitId != null) {
                        selectedTextId = hitId
                        showTextOptions = true
                    } else if (editor.canAddToActive()) {
                        selectedTextId = null
                        pendingTextPosition = world
                        pendingTextValue = ""
                        // Upright on screen, even on a turned canvas
                        pendingTextLook = lastTextLook().copy(angle = -viewport.rotation).sanitized()
                        pendingTextSizeDp = textSize
                        pendingTextSizeChanged = false
                        showTextDialog = true
                    }
                },
                onMoveText = { id, x, y ->
                    texts.firstOrNull { it.id == id }?.let { editor.updateText(it.copy(x = x, y = y)) }
                },
                onUndo = {
                    if (canUndo) {
                        editor.undo()
                        message(context.getString(R.string.msg_undone))
                    }
                },
                onRedo = {
                    if (canRedo) {
                        editor.redo()
                        message(context.getString(R.string.msg_redone))
                    }
                },
                onDrawingChange = { isDrawing = it },
                onStylusButtonPressed = {
                    currentTool = if (currentTool == ForkTool.ERASER) ForkTool.PEN else ForkTool.ERASER
                    HapticUtil.performToggleOn(haptics)
                }
            )
        }

        // While the options card is open, the first touch on the canvas just closes it
        if (optionsOpen) {
            Box(
                Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown().consume()
                            optionsOpen = false
                            do {
                                val event = awaitPointerEvent()
                                event.changes.forEach { it.consume() }
                            } while (event.changes.any { it.pressed })
                        }
                    }
            )
        }

        CanvasTopBar(
            canUndo = canUndo,
            canRedo = canRedo,
            zoomPercent = viewport.zoomPercent,
            rotationDegrees = viewport.rotationDegrees,
            showZoom = viewport.isTransformed,
            sharing = sharing || importingPhoto,
            hasPhoto = images.isNotEmpty(),
            onBack = onBack,
            onUndo = { editor.undo() },
            onRedo = { editor.redo() },
            onResetZoom = { scope.launch { viewport.animateReset() } },
            onShare = { share() },
            layersLabel = stringResource(
                R.string.cd_layers_on,
                layerMeta.layers.firstOrNull { it.id == activeLayer }?.let { layerName(it) } ?: ""
            ),
            onLayers = { editor.select(null); showLayers = true },
            onTakePhoto = { launchCamera() },
            onPickPhoto = {
                pickPhotos.safeLaunch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) {
                    message(context.getString(R.string.msg_no_app))
                }
            },
            onArrangePhotos = {
                if (layerMeta.photosHidden || layerMeta.photosLocked) {
                    message(
                        context.getString(R.string.msg_photos_locked),
                        actionLabel = context.getString(R.string.action_layers),
                        onAction = { editor.select(null); showLayers = true }
                    )
                } else {
                    currentTool = ForkTool.HAND
                    images.lastOrNull()?.let { editor.select(ItemRef.Image(it.id)) }
                    message(context.getString(R.string.msg_arrange_photos_hint))
                }
            },
            onExportFile = {
                val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
                exportFile.safeLaunch("canvas-$ts.canvas") { message(context.getString(R.string.msg_no_app)) }
            },
            onInvert = {
                editor.invert()
                message(context.getString(R.string.msg_ink_inverted), undoable = true)
            },
            onClear = { showClearConfirm = true },
            onSettings = { context.startActivity(Intent(context, ForkSettingsActivity::class.java)) },
            onAbout = { showAbout = true },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .graphicsLayer { alpha = chromeAlpha }
        )

        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 12.dp)
                .graphicsLayer { alpha = chromeAlpha },
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            NotesRolePanel(
                visible = false,
                isNotesRoleHeld = isNotesRoleHeld,
                isFloatingWindow = isFloatingWindow,
                isLaunchedFromLockScreen = launchedFromLockScreen,
                stylusMode = stylusMode,
                onRequestNotesRole = onRequestNotesRole,
                onLaunchContentCapture = onLaunchContentCapture,
                modifier = Modifier.fillMaxWidth()
            )

            SnackbarHost(snackbar, Modifier.widthIn(max = 440.dp))

            AnimatedVisibility(
                visible = optionsOpen,
                enter = fadeIn(spring(stiffness = Spring.StiffnessMediumLow)) +
                    scaleIn(
                        initialScale = 0.9f,
                        transformOrigin = TransformOrigin(0.5f, 1f),
                        animationSpec = spring(Spring.DampingRatioLowBouncy, Spring.StiffnessMediumLow)
                    ) +
                    slideInVertically(spring(Spring.DampingRatioLowBouncy, Spring.StiffnessMediumLow)) { it / 6 },
                exit = fadeOut(tween(120)) +
                    scaleOut(targetScale = 0.94f, transformOrigin = TransformOrigin(0.5f, 1f)) +
                    slideOutVertically(tween(160)) { it / 8 }
            ) {
                ToolOptionsPanel(
                    tool = currentTool,
                    color = if (currentTool == ForkTool.MEASURE) measureColor else currentColor,
                    penStyle = penStyle,
                    penWidth = penWidth,
                    arrowWidth = arrowWidth,
                lineArrow = lineArrow,
                    shapeType = shapeType,
                    shapeWidth = shapeWidth,
                    shapeFilled = shapeFilled,
                    textSize = textSize,
                    eraserSize = eraserSize,
                    measureWidth = measureWidth,
                    onColorChange = {
                        if (currentTool == ForkTool.MEASURE) measureColorArgb = it.toArgbInt() else colorArgb = it.toArgbInt()
                    },
                    onPenStyleChange = { penStyle = it },
                    onPenWidthChange = { penWidth = it },
                    onArrowWidthChange = { arrowWidth = it },
                    onLineArrowChange = { lineArrow = it },
                    onShapeTypeChange = { shapeType = it },
                    onShapeWidthChange = { shapeWidth = it },
                    onShapeFilledChange = { shapeFilled = it },
                    onTextSizeChange = { textSize = it },
                    onEraserSizeChange = { eraserSize = it },
                    onMeasureWidthChange = { measureWidth = it },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // Actions for the selected item (move tool)
            AnimatedVisibility(
                visible = selection != null,
                modifier = Modifier.padding(bottom = 10.dp),
                enter = fadeIn() + scaleIn(initialScale = 0.9f, transformOrigin = TransformOrigin(0.5f, 1f)),
                exit = fadeOut() + scaleOut(targetScale = 0.9f, transformOrigin = TransformOrigin(0.5f, 1f))
            ) {
                val sel = selection
                SelectionBar(
                    canEdit = sel is ItemRef.Text || sel is ItemRef.Measure,
                    canRecolor = sel?.canRecolor == true,
                    canDuplicate = sel != null && sel !is ItemRef.Image,
                    color = currentColor,
                    onEdit = {
                        when (sel) {
                            is ItemRef.Text -> texts.firstOrNull { it.id == sel.id }?.let { t ->
                                selectedTextId = t.id
                                pendingTextValue = t.text
                                pendingTextLook = pageContent.textLook(t.id)
                                pendingTextSizeDp = onScreenDp(t.size)
                                pendingTextSizeChanged = false
                                pendingTextPosition = Offset(t.x, t.y)
                                showTextDialog = true
                            }
                            is ItemRef.Measure ->
                                if (measurements.firstOrNull { it.id == sel.id }?.isLine == true) labellingLineId = sel.id
                                else editingMeasurementId = sel.id
                            else -> {}
                        }
                    },
                    onRecolor = { editor.recolorSelected(currentColor) },
                    onDuplicate = {
                        val d = with(density) { 24.dp.toPx() } / viewport.scale
                        editor.duplicateSelected(Offset(d, d))
                    },
                    onDelete = {
                        val wasPhoto = sel is ItemRef.Image
                        editor.deleteSelected()
                        message(context.getString(if (wasPhoto) R.string.msg_photo_removed else R.string.msg_item_deleted), undoable = true)
                    },
                    onDone = { editor.select(null) }
                )
            }

            Spacer(Modifier.size(10.dp))

            ToolDock(
                currentTool = currentTool,
                currentColor = if (currentTool == ForkTool.MEASURE) measureColor else currentColor,
                currentSizePx = when (currentTool) {
                    ForkTool.LINE -> arrowWidth
                    ForkTool.SHAPE -> shapeWidth
                    ForkTool.TEXT -> textSize / 4f
                    ForkTool.MEASURE -> measureWidth
                    else -> penWidth
                },
                optionsOpen = optionsOpen,
                onToolClick = { tool ->
                    if (tool == currentTool) {
                        optionsOpen = !optionsOpen
                        HapticUtil.performClick(haptics)
                    } else {
                        currentTool = tool
                        HapticUtil.performToggleOn(haptics)
                    }
                },
                onSwatchClick = {
                    if (currentTool == ForkTool.HAND || currentTool == ForkTool.ERASER) {
                        currentTool = ForkTool.PEN
                        optionsOpen = true
                    } else {
                        optionsOpen = !optionsOpen
                    }
                    HapticUtil.performClick(haptics)
                },
                modifier = Modifier.widthIn(max = 460.dp)
            )
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            icon = { Icon(painterResource(R.drawable.rounded_cleaning_services_24), contentDescription = null) },
            title = { Text(stringResource(R.string.clear_page_dialog_title)) },
            text = { Text(stringResource(R.string.clear_page_dialog_message)) },
            confirmButton = {
                Button(
                    onClick = {
                        editor.clearAnnotations()
                        showClearConfirm = false
                        message(context.getString(R.string.msg_page_cleared), undoable = true)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) { Text(stringResource(R.string.action_clear)) }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }

    if (showLayers) {
        LayersSheet(
            layers = layerMeta.layers,
            activeLayer = activeLayer,
            itemCount = { pageContent.countOn(it) },
            photoCount = images.size,
            photosHidden = layerMeta.photosHidden,
            photosLocked = layerMeta.photosLocked,
            onActivate = { editor.setActiveLayer(it) },
            onAdd = { editor.addLayer("") },
            onRename = { id, name -> editor.renameLayer(id, name) },
            onMove = { id, delta -> editor.moveLayer(id, delta) },
            onDelete = { editor.deleteLayer(it) },
            onHidden = { id, hidden -> editor.setLayerHidden(id, hidden) },
            onLocked = { id, locked -> editor.setLayerLocked(id, locked) },
            onPhotosHidden = { editor.setPhotosHidden(it) },
            onPhotosLocked = { editor.setPhotosLocked(it) },
            onDismiss = { showLayers = false }
        )
    }

    if (showAbout) {
        AboutBottomSheet(
            onDismissRequest = { showAbout = false },
            onToggleDeveloperMode = {}
        )
    }

    // Line tool: tap a line to name it (or delete it)
    measurements.firstOrNull { it.id == labellingLineId }?.let { line ->
        key(line.id) {
            LineLabelDialog(
                initial = line.label,
                onSave = { label ->
                    editor.updateMeasurement(line.copy(label = label))
                    labellingLineId = null
                },
                onDelete = {
                    editor.removeMeasurement(line.id)
                    labellingLineId = null
                    message(context.getString(R.string.msg_item_deleted), undoable = true)
                },
                onDismiss = { labellingLineId = null }
            )
        }
    }

    ForkTextOptionsDialog(
        visible = showTextOptions,
        text = texts.firstOrNull { it.id == selectedTextId }?.text.orEmpty(),
        onEdit = {
            texts.firstOrNull { it.id == selectedTextId }?.let { hit ->
                pendingTextValue = hit.text
                pendingTextLook = pageContent.textLook(hit.id)
                pendingTextSizeDp = onScreenDp(hit.size)
                pendingTextSizeChanged = false
                pendingTextPosition = Offset(hit.x, hit.y)
                showTextDialog = true
            }
            showTextOptions = false
        },
        onDelete = {
            selectedTextId?.let { editor.removeText(it) }
            selectedTextId = null
            showTextOptions = false
        },
        onCancel = {
            selectedTextId = null
            showTextOptions = false
        }
    )

    ForkTextInputDialog(
        visible = showTextDialog,
        isEditing = selectedTextId != null,
        currentValue = pendingTextValue,
        look = pendingTextLook,
        sizeDp = pendingTextSizeDp,
        onValueChange = { pendingTextValue = it },
        onLookChange = { pendingTextLook = it },
        onSizeChange = {
            pendingTextSizeDp = it
            pendingTextSizeChanged = true
        },
        onConfirm = {
            val editingId = selectedTextId
            val existing = texts.firstOrNull { it.id == editingId }
            // Trailing empty lines would only grow the box
            val value = pendingTextValue.trimEnd()
            val look = pendingTextLook
            lastTextLookJson = GsonProvider.create().toJson(look.copy(angle = 0f))
            val pageSize = pendingTextSizeDp * density.density / viewport.scale.coerceAtLeast(0.0001f)
            if (editingId != null && existing != null) {
                val size = if (pendingTextSizeChanged) pageSize else existing.size
                // Editing from the selection bar keeps the text selected
                editor.updateText(existing.copy(text = value, size = size), look, keepSelection = selection == ItemRef.Text(editingId))
            } else {
                editor.addText(
                    TextItem(
                        x = pendingTextPosition.x,
                        y = pendingTextPosition.y,
                        text = value,
                        size = pageSize,
                        color = currentColor
                    ),
                    look
                )
            }
            // The next new text starts at this size
            textSize = pendingTextSizeDp.coerceIn(TEXT_MIN, TEXT_MAX)
            showTextDialog = false
            selectedTextId = null
        },
        onDismiss = {
            showTextDialog = false
            selectedTextId = null
        }
    )

    // Measure: a new line asks for its value; tapping one edits it
    val editingMeasurement = measurements.firstOrNull { it.id == editingMeasurementId }
    val dialogMeasurement = pendingMeasurement ?: editingMeasurement
    if (dialogMeasurement != null) {
        val others = measurements.filterNot { it.id == dialogMeasurement.id }
        key(dialogMeasurement.id) {
            MeasurementDialog(
                isEditing = editingMeasurement != null,
                initialLabel = dialogMeasurement.label,
                initialValue = dialogMeasurement.value,
                initialUnit = if (editingMeasurement != null) dialogMeasurement.measureUnit else defaultUnit,
                estimate = { unit ->
                    // Only measurements on the same photo share its scale
                    val mid = Offset(
                        (dialogMeasurement.x1 + dialogMeasurement.x2) / 2f,
                        (dialogMeasurement.y1 + dialogMeasurement.y2) / 2f
                    )
                    val onPhoto = images.lastOrNull { it.contains(mid) }
                    val sameScale = if (onPhoto == null) others else others.filter {
                        images.lastOrNull { img -> img.contains(Offset((it.x1 + it.x2) / 2f, (it.y1 + it.y2) / 2f)) }?.id == onPhoto.id
                    }
                    MeasureFormat.estimate(dialogMeasurement.pixelLength, unit, sameScale)
                },
                recentLabels = others.filterNot { it.isLine }.asReversed().map { it.label },
                onConfirm = { label, value, unit ->
                    val done = dialogMeasurement.copy(label = label, value = value, unit = unit.key)
                    if (editingMeasurement != null) editor.updateMeasurement(done) else editor.addMeasurement(done)
                    ForkSettings.setMeasureUnit(unit)
                    pendingMeasurement = null
                    editingMeasurementId = null
                    HapticUtil.performSuccess(haptics)
                },
                onDelete = if (editingMeasurement != null) {
                    {
                        editor.removeMeasurement(editingMeasurement.id)
                        editingMeasurementId = null
                        message(context.getString(R.string.msg_measurement_deleted), undoable = true)
                    }
                } else null,
                onDismiss = {
                    pendingMeasurement = null
                    editingMeasurementId = null
                }
            )
        }
    }
}

private fun Color.toArgbInt(): Int = toArgb()

private const val MAX_PICK = 30
private const val SHARE_MAX_SIDE = 3072f
