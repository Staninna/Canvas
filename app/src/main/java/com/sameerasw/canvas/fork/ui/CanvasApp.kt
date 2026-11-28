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
import com.sameerasw.canvas.util.CanvasSharingHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.sameerasw.canvas.ui.components.NotesRolePanel
import com.sameerasw.canvas.fork.ui.chrome.CanvasTopBar
import com.sameerasw.canvas.fork.ui.chrome.ToolDock
import com.sameerasw.canvas.fork.ui.chrome.ToolOptionsPanel
import com.sameerasw.canvas.fork.ui.dialogs.ForkTextInputDialog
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
 * The page editor: one page of a project, its photo and everything drawn on it.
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
    val photo by editor.photo.collectAsState()
    val photoUri = remember(photo) { editor.photoUri(photo) }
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
    var currentTool by rememberSaveable { mutableStateOf(if (photo != null) ForkTool.MEASURE else ForkTool.PEN) }
    var colorArgb by rememberSaveable { mutableStateOf(if (dark) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()) }
    val currentColor = Color(colorArgb)
    var penStyle by rememberSaveable { mutableStateOf(PenStyle.NORMAL) }
    var penWidth by rememberSaveable { mutableFloatStateOf(4f) }
    var arrowWidth by rememberSaveable { mutableFloatStateOf(5f) }
    var shapeType by rememberSaveable { mutableStateOf(ShapeType.RECTANGLE) }
    var shapeWidth by rememberSaveable { mutableFloatStateOf(5f) }
    var shapeFilled by rememberSaveable { mutableStateOf(false) }
    var textSize by rememberSaveable { mutableFloatStateOf(48f) }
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
    var selectedTextId by remember { mutableStateOf<Long?>(null) }
    var canvasViewSize by remember { mutableStateOf(IntSize(1, 1)) }
    var photoSize by remember { mutableStateOf<IntSize?>(null) }
    var fittedTo by remember { mutableStateOf<IntSize?>(null) }
    var pendingMeasurement by remember { mutableStateOf<Measurement?>(null) }
    var editingMeasurementId by remember { mutableStateOf<Long?>(null) }
    val importingPhoto by editor.importingPhoto.collectAsState()
    val photoImportFailed by editor.photoImportFailed.collectAsState()

    BackHandler(enabled = optionsOpen) { optionsOpen = false }
    BackHandler(enabled = !optionsOpen) { onBack() }

    fun message(text: String, undoable: Boolean = false) {
        val stepAtMessage = editor.editCount.value
        undoSnackStep = if (undoable) stepAtMessage else null
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val result = snackbar.showSnackbar(
                message = text,
                actionLabel = if (undoable) context.getString(R.string.action_undo) else null,
                duration = SnackbarDuration.Short
            )
            // Undo only the change this message announced, not something done after it
            if (result == SnackbarResult.ActionPerformed && editor.editCount.value == stepAtMessage) editor.undo()
        }
    }

    // A photo opens fitted between the toolbars; that view is also where "reset zoom" goes.
    val statusTopPx = with(density) { WindowInsets.statusBars.asPaddingValues().calculateTopPadding().toPx() }
    val navBottomPx = with(density) { WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding().toPx() }
    LaunchedEffect(photoSize, canvasViewSize) {
        val size = photoSize ?: return@LaunchedEffect
        if (size == fittedTo || canvasViewSize.width <= 1) return@LaunchedEffect
        with(density) {
            viewport.fitHome(
                worldW = size.width.toFloat(),
                worldH = size.height.toFloat(),
                viewW = canvasViewSize.width.toFloat(),
                viewH = canvasViewSize.height.toFloat(),
                top = statusTopPx + 72.dp.toPx(),
                bottom = navBottomPx + 92.dp.toPx(),
                side = 12.dp.toPx()
            )
        }
        fittedTo = size
    }

    // Photo for this page: from the camera or the photo picker, copied into app storage
    var cameraTarget by rememberSaveable { mutableStateOf<String?>(null) }
    fun usePhoto(uri: Uri) {
        editor.importPhoto(uri)
        currentTool = ForkTool.MEASURE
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
        if (ok && target != null) usePhoto(Uri.parse(target))
    }
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) usePhoto(uri)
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
            CanvasSharingHelper.exportCanvas(context, editor.currentContent().toUpstreamModel(photoUri), uri)
            message(context.getString(R.string.msg_canvas_exported))
        }
    }

    val pageBackground = MaterialTheme.colorScheme.background
    fun share() {
        val content = editor.currentContent()
        if (content.isEmpty && photo == null) {
            message(context.getString(R.string.msg_nothing_to_export))
            return
        }
        sharing = true
        scope.launch {
            try {
                val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                val bmp = withContext(Dispatchers.Default) {
                    val name = photo
                    val photoBitmap = name?.let { PhotoStore.decode(context, it) }
                    try {
                        PageRenderer.renderPage(
                            context = context,
                            content = content,
                            photo = photoBitmap,
                            photoWorldSize = photoBitmap?.let { IntSize(it.width, it.height) },
                            maxSide = 3072,
                            background = pageBackground
                        )
                    } catch (e: OutOfMemoryError) {
                        null
                    } finally {
                        photoBitmap?.recycle()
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
                pendingMeasurement = pendingMeasurement
                    ?: measurements.firstOrNull { it.id == editingMeasurementId },
                penWidth = penWidth,
                currentColor = if (currentTool == ForkTool.MEASURE) measureColor else currentColor,
                currentPenStyle = penStyle,
                currentShapeType = shapeType,
                arrowWidth = arrowWidth,
                shapeWidth = shapeWidth,
                shapeFilled = shapeFilled,
                eraserRadiusPx = eraserRadiusPx,
                measureWidth = measureWidth,
                measureLabelSizePx = with(density) { 15.dp.toPx() },
                canvasBackground = canvasBackground,
                fingerGesturesEnabled = fingerGestures,
                photoUri = photoUri,
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged { canvasViewSize = it },
                onPhotoLoaded = { photoSize = it },
                onAddStroke = { editor.addStroke(it) },
                onErase = { erased, textIds, measurementIds -> editor.erase(erased, textIds, measurementIds) },
                onMeasure = { start, end, width, labelSize ->
                    pendingMeasurement = Measurement.of(
                        id = System.currentTimeMillis(),
                        start = start,
                        end = end,
                        unit = defaultUnit.key,
                        color = measureColor,
                        width = width,
                        labelSize = labelSize
                    )
                },
                onMeasurementTap = { id ->
                    if (id != null) editingMeasurementId = id
                    else message(context.getString(R.string.msg_measure_hint))
                },
                onTextTap = { world, hitId ->
                    if (hitId != null) {
                        selectedTextId = hitId
                        showTextOptions = true
                    } else {
                        selectedTextId = null
                        pendingTextPosition = world
                        pendingTextValue = ""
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
            showZoom = viewport.isTransformed,
            sharing = sharing || importingPhoto,
            hasPhoto = photo != null,
            onBack = onBack,
            onUndo = { editor.undo() },
            onRedo = { editor.redo() },
            onResetZoom = { scope.launch { viewport.animateReset() } },
            onShare = { share() },
            onTakePhoto = { launchCamera() },
            onPickPhoto = { pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            onRemovePhoto = {
                editor.setPhoto(null)
                message(context.getString(R.string.msg_photo_removed), undoable = true)
            },
            onExportFile = {
                val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
                exportFile.launch("canvas-$ts.canvas")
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
                    onShapeTypeChange = { shapeType = it },
                    onShapeWidthChange = { shapeWidth = it },
                    onShapeFilledChange = { shapeFilled = it },
                    onTextSizeChange = { textSize = it },
                    onEraserSizeChange = { eraserSize = it },
                    onMeasureWidthChange = { measureWidth = it },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Spacer(Modifier.size(10.dp))

            ToolDock(
                currentTool = currentTool,
                currentColor = if (currentTool == ForkTool.MEASURE) measureColor else currentColor,
                currentSizePx = when (currentTool) {
                    ForkTool.ARROW -> arrowWidth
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

    if (showAbout) {
        AboutBottomSheet(
            onDismissRequest = { showAbout = false },
            onToggleDeveloperMode = {}
        )
    }

    ForkTextOptionsDialog(
        visible = showTextOptions,
        text = texts.firstOrNull { it.id == selectedTextId }?.text.orEmpty(),
        onEdit = {
            texts.firstOrNull { it.id == selectedTextId }?.let { hit ->
                pendingTextValue = hit.text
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
        onValueChange = { pendingTextValue = it },
        onConfirm = {
            val editingId = selectedTextId
            val existing = texts.firstOrNull { it.id == editingId }
            if (editingId != null && existing != null) {
                editor.updateText(existing.copy(text = pendingTextValue))
            } else {
                editor.addText(
                    TextItem(
                        x = pendingTextPosition.x,
                        y = pendingTextPosition.y,
                        text = pendingTextValue,
                        size = textSize,
                        color = currentColor
                    )
                )
            }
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
                estimate = { unit -> MeasureFormat.estimate(dialogMeasurement.pixelLength, unit, others) },
                recentLabels = others.asReversed().map { it.label },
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
