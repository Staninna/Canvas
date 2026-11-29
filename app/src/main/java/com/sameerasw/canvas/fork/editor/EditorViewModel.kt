package com.sameerasw.canvas.fork.editor

import android.app.Application
import android.net.Uri
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.sameerasw.canvas.data.TextItem
import com.sameerasw.canvas.fork.projects.Measurement
import androidx.compose.ui.geometry.Offset
import com.sameerasw.canvas.fork.projects.Attached
import com.sameerasw.canvas.fork.projects.ItemRef
import com.sameerasw.canvas.fork.projects.Layer
import com.sameerasw.canvas.fork.projects.canEdit
import com.sameerasw.canvas.fork.projects.layer
import com.sameerasw.canvas.fork.projects.layerList
import com.sameerasw.canvas.fork.projects.minusStrokes
import com.sameerasw.canvas.fork.projects.plusStroke
import com.sameerasw.canvas.fork.projects.plusText
import com.sameerasw.canvas.fork.projects.TextLook
import com.sameerasw.canvas.fork.projects.withTextLook
import com.sameerasw.canvas.fork.projects.removeLayer
import com.sameerasw.canvas.fork.projects.strokeLayer
import com.sameerasw.canvas.fork.projects.textLayer
import com.sameerasw.canvas.fork.projects.Similarity
import com.sameerasw.canvas.fork.projects.duplicateItem
import com.sameerasw.canvas.fork.projects.has
import com.sameerasw.canvas.fork.projects.recolorItem
import com.sameerasw.canvas.fork.projects.removeItem
import com.sameerasw.canvas.fork.projects.transformItem
import com.sameerasw.canvas.fork.projects.PageContent
import com.sameerasw.canvas.fork.projects.PlacedImage
import com.sameerasw.canvas.fork.projects.RotatedShape
import com.sameerasw.canvas.fork.projects.attachedTo
import com.sameerasw.canvas.fork.projects.moveAttached
import com.sameerasw.canvas.fork.projects.placeNewImage
import com.sameerasw.canvas.fork.ui.PageRenderer
import com.sameerasw.canvas.fork.projects.PhotoStore
import com.sameerasw.canvas.fork.projects.ProjectRepository
import com.sameerasw.canvas.model.DrawStroke
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The page being edited: its photos, strokes, text and measurements, with undo/redo, saved to
 * the project store shortly after every change.
 *
 * Upstream's CanvasViewModel can only hold its one canvas, so pages get this instead; the
 * editing operations mirror upstream's (same snapshot-based undo, capped at 50 steps).
 * Opening another page starts a fresh history, so undo never reaches into a different page.
 */
class EditorViewModel(application: Application) : AndroidViewModel(application) {
    private val repo = ProjectRepository.get(application)

    private data class Snapshot(
        val strokes: List<DrawStroke>,
        val texts: List<TextItem>,
        val measurements: List<Measurement>,
        val images: List<PlacedImage>,
        val shapes: List<RotatedShape>,
        val layers: LayerMeta
    )

    /**
     * Which layer everything is on, the layers themselves, and how each text looks (see
     * [PageContent]).
     */
    data class LayerMeta(
        val layers: List<Layer> = listOf(Layer.DEFAULT),
        val strokeLayers: List<Long> = emptyList(),
        val textLayers: Map<String, Long> = emptyMap(),
        val photosHidden: Boolean = false,
        val photosLocked: Boolean = false,
        val textLooks: Map<String, TextLook> = emptyMap()
    )

    private val _layerMeta = MutableStateFlow(LayerMeta())
    val layerMeta = _layerMeta.asStateFlow()

    private val _activeLayer = MutableStateFlow(0L)
    /** The layer new things are drawn on. */
    val activeLayer = _activeLayer.asStateFlow()

    private val _drawBlocked = MutableStateFlow(0)
    /** Goes up when something could not be added because the active layer is hidden or locked. */
    val drawBlocked = _drawBlocked.asStateFlow()

    private var projectId: Long = 0L

    private val _pageId = MutableStateFlow<Long?>(null)
    /** The page that is loaded, or null while none is. */
    val pageId: StateFlow<Long?> = _pageId.asStateFlow()

    private val _strokes = MutableStateFlow<List<DrawStroke>>(emptyList())
    val strokes = _strokes.asStateFlow()

    private val _texts = MutableStateFlow<List<TextItem>>(emptyList())
    val texts = _texts.asStateFlow()

    private val _measurements = MutableStateFlow<List<Measurement>>(emptyList())
    val measurements = _measurements.asStateFlow()

    private val _shapes = MutableStateFlow<List<RotatedShape>>(emptyList())
    /** Rectangles and triangles drawn on a turned canvas. */
    val shapes = _shapes.asStateFlow()

    private val _images = MutableStateFlow<List<PlacedImage>>(emptyList())
    /** The page's photos, in drawing order (last on top). */
    val images = _images.asStateFlow()

    private val _selection = MutableStateFlow<ItemRef?>(null)
    /** The item selected with the move tool, if any. */
    val selection = _selection.asStateFlow()

    private val _canUndo = MutableStateFlow(false)
    val canUndo = _canUndo.asStateFlow()

    private val _canRedo = MutableStateFlow(false)
    val canRedo = _canRedo.asStateFlow()

    private val _editCount = MutableStateFlow(0)
    /** Goes up with every edit, undo and redo; lets a snackbar's Undo check nothing happened since. */
    val editCount = _editCount.asStateFlow()

    private val _importingPhoto = MutableStateFlow(false)
    val importingPhoto = _importingPhoto.asStateFlow()

    private val _photoImportFailed = MutableStateFlow(false)
    /** Set when a photo could not be read; the screen shows a message and calls [clearPhotoImportFailed]. */
    val photoImportFailed = _photoImportFailed.asStateFlow()

    private val undoStack = ArrayDeque<Snapshot>()
    private val redoStack = ArrayDeque<Snapshot>()
    private var saveJob: Job? = null
    private var dirty = false
    private var loading: Job? = null
    private var pendingPage: Long? = null

    /** False when the page's stored content could not be read: then it is never saved over. */
    private var readable = true

    /** An old-style photo of this page that could not be placed; saves keep pointing at it. */
    private var keepPhoto: String? = null

    private val _unreadable = MutableStateFlow(false)
    /** True while the open page could not be read (the screen says that changes are not saved). */
    val unreadable = _unreadable.asStateFlow()

    /** Loads [pageId] (saving the page that was open first). Does nothing if it is already open. */
    fun open(pageId: Long) {
        if (pendingPage == pageId) return
        if (_pageId.value == pageId) {
            // Back to the page that is still loaded: drop a load of another page started meanwhile
            loading?.cancel()
            pendingPage = null
            return
        }
        flush()
        pendingPage = pageId
        loading?.cancel()
        loading = viewModelScope.launch {
            val page = repo.page(pageId)
            if (page == null) {
                pendingPage = null
                return@launch
            }
            val loaded = repo.loadForEditing(page)
            val content = loaded.content
            readable = loaded.readable
            keepPhoto = loaded.keepPhoto
            _unreadable.value = !loaded.readable
            undoStack.clear()
            redoStack.clear()
            _canUndo.value = false
            _canRedo.value = false
            projectId = page.projectId
            _strokes.value = content.strokes
            _texts.value = content.texts
            _measurements.value = content.measurements
            _images.value = content.images
            _shapes.value = content.shapes
            _layerMeta.value = metaOf(content)
            _activeLayer.value = content.layerList.last().id
            transform = null
            movingMeasurement = null
            itemTransform = null
            _selection.value = null
            dirty = false
            _pageId.value = pageId
            pendingPage = null
        }
    }

    /** Saves now if anything changed. Called when leaving the page and when the app goes away. */
    fun flush() {
        saveJob?.cancel()
        saveJob = null
        saveNow()
    }

    private fun saveNow() {
        val id = _pageId.value ?: return
        if (!dirty) return
        dirty = false
        // Never overwrite a page whose stored content could not be read
        if (!readable) return
        repo.savePage(id, projectId, currentContent(), keepPhoto)
    }

    private fun changed() {
        _editCount.value++
        dirty = true
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            delay(SAVE_DELAY_MS)
            saveNow()
        }
    }

    private fun snapshot() = Snapshot(_strokes.value, _texts.value, _measurements.value, _images.value, _shapes.value, _layerMeta.value)

    private fun restore(s: Snapshot) {
        _strokes.value = s.strokes
        _texts.value = s.texts
        _measurements.value = s.measurements
        _images.value = s.images
        _shapes.value = s.shapes
        // Hiding and locking are view choices, not edits: undo keeps them as they are now
        val now = _layerMeta.value
        _layerMeta.value = s.layers.copy(
            layers = s.layers.layers.map { l -> now.layers.firstOrNull { it.id == l.id }?.let { l.copy(hidden = it.hidden, locked = it.locked) } ?: l },
            photosHidden = now.photosHidden,
            photosLocked = now.photosLocked
        )
        ensureActiveLayer()
    }

    private fun metaOf(c: PageContent) = LayerMeta(
        layers = c.layerList,
        strokeLayers = c.strokes.indices.map { c.strokeLayer(it) },
        textLayers = c.texts.associate { it.id.toString() to c.textLayer(it.id) },
        photosHidden = c.photosHidden,
        photosLocked = c.photosLocked,
        textLooks = c.textLooks.filterKeys { k -> c.texts.any { it.id.toString() == k } }
    )

    /** The active layer always exists; it moves to the top one when its layer goes away. */
    private fun ensureActiveLayer() {
        val layers = _layerMeta.value.layers
        if (layers.none { it.id == _activeLayer.value }) _activeLayer.value = layers.last().id
    }

    /**
     * False (and a [drawBlocked] message) when the active layer is hidden or locked. Ask before
     * opening a dialog for something new, so nobody types a value only to have it refused.
     */
    fun canAddToActive(): Boolean {
        val l = _layerMeta.value.layers.firstOrNull { it.id == _activeLayer.value }
        val ok = l == null || (!l.hidden && !l.locked)
        if (!ok) _drawBlocked.value++
        return ok
    }

    /**
     * Records the current state for undo, then applies [change] and schedules a save. The
     * selection is dropped unless [keepSelection] (its reference may no longer fit the page).
     */
    private inline fun edit(keepSelection: Boolean = false, change: () -> Unit) {
        if (_pageId.value == null) return
        finishTransform()
        undoStack.addLast(snapshot())
        if (undoStack.size > MAX_UNDO) undoStack.removeFirst()
        redoStack.clear()
        if (!keepSelection) _selection.value = null
        change()
        _canUndo.value = true
        _canRedo.value = false
        changed()
    }

    fun addStroke(stroke: DrawStroke) {
        if (!canAddToActive()) return
        edit { apply(currentContent().plusStroke(stroke, _activeLayer.value)) }
    }

    fun addText(item: TextItem, look: TextLook = TextLook()) {
        if (!canAddToActive()) return
        edit { apply(currentContent().plusText(item, _activeLayer.value, look)) }
    }

    /** Puts text [item] (same id) in place of the old one, and gives it [look] when not null. */
    fun updateText(item: TextItem, look: TextLook? = null, keepSelection: Boolean = false) = edit(keepSelection) {
        val c = currentContent()
        val updated = c.copy(texts = c.texts.map { if (it.id == item.id) item else it })
        apply(if (look != null) updated.withTextLook(item.id, look) else updated)
    }

    fun removeText(id: Long) = edit { _texts.value = _texts.value.filterNot { it.id == id } }

    fun addMeasurement(m: Measurement) {
        if (!canAddToActive()) return
        edit { _measurements.value = _measurements.value + m.copy(layer = _activeLayer.value) }
    }

    fun updateMeasurement(m: Measurement) = edit {
        _measurements.value = _measurements.value.map { if (it.id == m.id) m else it }
    }

    fun removeMeasurement(id: Long) = edit {
        _measurements.value = _measurements.value.filterNot { it.id == id }
    }

    fun addShape(shape: RotatedShape) {
        if (!canAddToActive()) return
        edit { _shapes.value = _shapes.value + shape.copy(layer = _activeLayer.value) }
    }

    /** One eraser swipe: everything it touched goes in one undo step. */
    fun erase(strokes: Set<DrawStroke>, textIds: Set<Long>, measurementIds: Set<Long>, shapeIds: Set<Long> = emptySet()) {
        if (strokes.isEmpty() && textIds.isEmpty() && measurementIds.isEmpty() && shapeIds.isEmpty()) return
        edit {
            if (shapeIds.isNotEmpty()) _shapes.value = _shapes.value.filterNot { it.id in shapeIds }
            if (strokes.isNotEmpty()) {
                val c = currentContent()
                apply(c.minusStrokes(c.strokes.indices.filter { c.strokes[it] in strokes }.toSet()))
            }
            if (textIds.isNotEmpty()) _texts.value = _texts.value.filterNot { it.id in textIds }
            if (measurementIds.isNotEmpty()) {
                _measurements.value = _measurements.value.filterNot { it.id in measurementIds }
            }
        }
    }

    /**
     * Copies picked or captured photos into app storage and places them on the open page, beside
     * what is already there, in one undo step. Runs in the ViewModel, so rotating the phone
     * meanwhile does not lose them.
     */
    fun importPhotos(uris: List<Uri>) {
        val target = _pageId.value ?: return
        if (uris.isEmpty()) return
        _importingPhoto.value = true
        viewModelScope.launch {
            val names = uris.mapNotNull { repo.importPhoto(it) }
            val sized = withContext(Dispatchers.IO) {
                names.mapNotNull { n -> PhotoStore.size(getApplication(), n)?.let { n to it } }
            }
            _importingPhoto.value = false
            if (sized.size < uris.size) _photoImportFailed.value = true
            if (sized.isEmpty() || _pageId.value != target) return@launch
            addImages(sized)
        }
    }

    private fun addImages(files: List<Pair<String, Pair<Int, Int>>>) = edit {
        var content = currentContent()
        val bounds = PageRenderer.contentBounds(getApplication(), content)
        var right = bounds?.right
        val top = bounds?.top
        var nextId = (content.images.maxOfOrNull { it.id } ?: 0L) + 1L
        files.forEach { (name, size) ->
            val img = content.placeNewImage(nextId++, name, size.first, size.second, right, top)
            content = content.copy(images = content.images + img)
            right = img.right
        }
        _images.value = content.images
        // A photo you just added should be seen and movable
        val meta = _layerMeta.value
        if (meta.photosHidden || meta.photosLocked) _layerMeta.value = meta.copy(photosHidden = false, photosLocked = false)
    }

    /** Removes a photo from the page (drawings on it stay). The file stays for undo. */
    fun removeImage(id: Long) = edit { _images.value = _images.value.filterNot { it.id == id } }

    private class Transform(val base: Snapshot, val start: PlacedImage, val attached: Attached)
    private var transform: Transform? = null

    /**
     * Starts moving or resizing photo [id]: one undo step for the whole drag. Drawings that sit
     * entirely on the photo go along with it. The photo comes to the front.
     */
    fun beginImageTransform(id: Long): Boolean {
        if (_pageId.value == null) return false
        finishTransform()
        val img = _images.value.firstOrNull { it.id == id } ?: return false
        undoStack.addLast(snapshot())
        if (undoStack.size > MAX_UNDO) undoStack.removeFirst()
        redoStack.clear()
        _canUndo.value = true
        _canRedo.value = false
        val front = _images.value.filterNot { it.id == id } + img
        _images.value = front
        val base = snapshot()
        // Drawings on locked or hidden layers stay where they are
        val c = currentContent()
        val att = c.attachedTo(img)
        transform = Transform(
            base,
            img,
            att.copy(
                strokes = att.strokes.filter { c.canEdit(ItemRef.Stroke(it)) }.toSet(),
                texts = att.texts.filter { c.canEdit(ItemRef.Text(it)) }.toSet(),
                measurements = att.measurements.filter { c.canEdit(ItemRef.Measure(it)) }.toSet(),
                shapes = att.shapes.filter { c.canEdit(ItemRef.Shape(it)) }.toSet()
            )
        )
        return true
    }

    /** Puts the photo being transformed at [x], [y] with width [w] (height follows the aspect ratio). */
    fun updateImageTransform(x: Float, y: Float, w: Float) {
        val t = transform ?: return
        val start = t.start
        val width = w.coerceAtLeast(start.w * 0.05f)
        val moved = start.copy(x = x, y = y, w = width, h = width * start.h / start.w)
        val base = t.base
        val content = PageContent(base.strokes, base.texts, base.measurements, base.images, base.shapes)
            .moveAttached(t.attached, start, moved)
        _strokes.value = content.strokes
        _texts.value = content.texts
        _measurements.value = content.measurements
        _shapes.value = content.shapes
        _images.value = base.images.map { if (it.id == start.id) moved else it }
    }

    fun endImageTransform() = finishTransform()

    private var movingMeasurement: Long? = null

    /** Starts moving measurement [id] (an end or the whole line): one undo step for the drag. */
    fun beginMeasurementMove(id: Long): Boolean {
        if (_pageId.value == null) return false
        finishTransform()
        if (_measurements.value.none { it.id == id }) return false
        undoStack.addLast(snapshot())
        if (undoStack.size > MAX_UNDO) undoStack.removeFirst()
        redoStack.clear()
        _canUndo.value = true
        _canRedo.value = false
        movingMeasurement = id
        return true
    }

    /** The measurement being moved, now at [m]'s position. */
    fun updateMeasurementMove(m: Measurement) {
        if (movingMeasurement != m.id) return
        _measurements.value = _measurements.value.map { if (it.id == m.id) m else it }
    }

    fun endMeasurementMove() = finishTransform()

    /**
     * Ends a photo drag. Any other change (a photo import finishing, undo, an edit) ends it
     * first, so the drag can never overwrite that change with its starting state.
     */
    private fun finishTransform() {
        if (transform == null && movingMeasurement == null && itemTransform == null) return
        transform = null
        movingMeasurement = null
        itemTransform = null
        changed()
    }

    // ---- Selecting and editing any item (move tool) ----

    /** Selects [ref] (or nothing). */
    fun select(ref: ItemRef?) {
        if (ref != null && (!currentContent().has(ref) || !currentContent().canEdit(ref))) return
        _selection.value = ref
    }

    private fun apply(c: PageContent) {
        _layerMeta.value = metaOf(c)
        _strokes.value = c.strokes
        _texts.value = c.texts
        _measurements.value = c.measurements
        _shapes.value = c.shapes
        _images.value = c.images
    }

    private class ItemTransform(val base: PageContent, val ref: ItemRef, val newShapeId: Long)
    private var itemTransform: ItemTransform? = null

    /** Starts moving, scaling or turning the selected item: one undo step for the drag. */
    fun beginItemTransform(): Boolean {
        val ref = _selection.value ?: return false
        if (ref is ItemRef.Image) return beginImageTransform(ref.id)
        if (_pageId.value == null || !currentContent().has(ref)) return false
        finishTransform()
        undoStack.addLast(snapshot())
        if (undoStack.size > MAX_UNDO) undoStack.removeFirst()
        redoStack.clear()
        _canUndo.value = true
        _canRedo.value = false
        val newId = (_shapes.value.maxOfOrNull { it.id } ?: 0L).coerceAtLeast(System.currentTimeMillis()) + 1L
        itemTransform = ItemTransform(currentContent(), ref, newId)
        return true
    }

    /** The selected item, moved, scaled and turned by [t] from where the drag started. */
    fun updateItemTransform(t: Similarity) {
        val img = transform
        if (img != null) {
            // Photos stay level; drawings on them follow (see beginImageTransform)
            val start = img.start
            val tl = Similarity(t.pivot, t.translate, t.scale).map(Offset(start.x, start.y))
            updateImageTransform(tl.x, tl.y, start.w * t.scale)
            return
        }
        val it = itemTransform ?: return
        val (content, ref) = it.base.transformItem(it.ref, t, it.newShapeId)
        apply(content)
        _selection.value = ref
    }

    fun endItemTransform() = finishTransform()

    /** Deletes the selected item. */
    fun deleteSelected() {
        val ref = _selection.value ?: return
        if (!currentContent().has(ref)) return
        edit { apply(currentContent().removeItem(ref)) }
    }

    /** Copies the selected item a little to the side and selects the copy. */
    fun duplicateSelected(offset: Offset) {
        val ref = _selection.value ?: return
        if (ref is ItemRef.Image || !currentContent().has(ref)) return
        val newId = System.currentTimeMillis()
        edit(keepSelection = true) {
            val (content, copyRef) = currentContent().duplicateItem(ref, offset, newId)
            apply(content)
            _selection.value = copyRef
        }
    }

    /** Gives the selected item [color]. */
    fun recolorSelected(color: Color) {
        val ref = _selection.value ?: return
        if (!ref.canRecolor || !currentContent().has(ref)) return
        edit(keepSelection = true) { apply(currentContent().recolorItem(ref, color)) }
    }

    fun clearPhotoImportFailed() {
        _photoImportFailed.value = false
    }

    /** Removes the drawing and notes but keeps the photos, and everything on locked layers. */
    fun clearAnnotations() = edit {
        val c = currentContent()
        fun locked(id: Long) = c.layer(id)?.locked == true
        val cleared = c.minusStrokes(c.strokes.indices.filter { !locked(c.strokeLayer(it)) }.toSet())
        apply(
            cleared.copy(
                texts = cleared.texts.filter { locked(c.textLayer(it.id)) },
                measurements = cleared.measurements.filter { locked(it.layer) },
                shapes = cleared.shapes.filter { locked(it.layer) }
            )
        )
    }

    // ---- Layers ----

    fun setActiveLayer(id: Long) {
        if (_layerMeta.value.layers.any { it.id == id }) _activeLayer.value = id
    }

    /** Adds a layer on top and makes it the active one. */
    fun addLayer(name: String) = edit {
        val meta = _layerMeta.value
        val id = (meta.layers.maxOfOrNull { it.id } ?: 0L) + 1L
        _layerMeta.value = meta.copy(layers = meta.layers + Layer(id, name.trim()))
        _activeLayer.value = id
    }

    fun renameLayer(id: Long, name: String) = edit(keepSelection = true) {
        val meta = _layerMeta.value
        _layerMeta.value = meta.copy(layers = meta.layers.map { if (it.id == id) it.copy(name = name.trim()) else it })
    }

    /** Moves a layer up (+1, toward the top) or down (-1) in the stack. */
    fun moveLayer(id: Long, delta: Int) {
        val layers = _layerMeta.value.layers
        val i = layers.indexOfFirst { it.id == id }
        val j = i + delta
        if (i < 0 || j !in layers.indices) return
        edit(keepSelection = true) {
            val list = layers.toMutableList()
            val l = list.removeAt(i)
            list.add(j, l)
            _layerMeta.value = _layerMeta.value.copy(layers = list)
        }
    }

    /** Deletes a layer and everything on it (undo brings it back). The last layer stays. */
    fun deleteLayer(id: Long) {
        if (_layerMeta.value.layers.size <= 1) return
        edit {
            apply(currentContent().removeLayer(id))
            ensureActiveLayer()
        }
    }

    /** Hides or shows a layer. Not an undo step: it only changes what you see. */
    fun setLayerHidden(id: Long, hidden: Boolean) = setLayerFlags(id) { it.copy(hidden = hidden) }

    /** Locks or unlocks a layer. Not an undo step. */
    fun setLayerLocked(id: Long, locked: Boolean) = setLayerFlags(id) { it.copy(locked = locked) }

    private inline fun setLayerFlags(id: Long, change: (Layer) -> Layer) {
        if (_pageId.value == null) return
        finishTransform()
        val meta = _layerMeta.value
        _layerMeta.value = meta.copy(layers = meta.layers.map { if (it.id == id) change(it) else it })
        // Something selected on a layer that just got hidden or locked can't stay selected
        val sel = _selection.value
        if (sel != null && !currentContent().canEdit(sel)) _selection.value = null
        // Draw on a layer you can see: move off a hidden/locked active layer if there is another
        val active = _layerMeta.value.layers.firstOrNull { it.id == _activeLayer.value }
        if (active != null && (active.hidden || active.locked)) {
            _layerMeta.value.layers.lastOrNull { !it.hidden && !it.locked }?.let { _activeLayer.value = it.id }
        }
        changed()
    }

    fun setPhotosHidden(hidden: Boolean) = setPhotoFlags { it.copy(photosHidden = hidden) }
    fun setPhotosLocked(locked: Boolean) = setPhotoFlags { it.copy(photosLocked = locked) }

    private inline fun setPhotoFlags(change: (LayerMeta) -> LayerMeta) {
        if (_pageId.value == null) return
        finishTransform()
        _layerMeta.value = change(_layerMeta.value)
        if (_selection.value is ItemRef.Image && !currentContent().canEdit(_selection.value!!)) _selection.value = null
        changed()
    }

    /** Swaps black and white ink (colored ink stays), like upstream's invert. */
    fun invert() = edit {
        fun flip(c: Color): Color {
            val max = maxOf(c.red, c.green, c.blue)
            val min = minOf(c.red, c.green, c.blue)
            return if (max - min < 0.1f) Color(1f - c.red, 1f - c.green, 1f - c.blue, c.alpha) else c
        }
        _strokes.value = _strokes.value.map { it.copy(color = flip(it.color)) }
        _texts.value = _texts.value.map { it.copy(color = flip(it.color)) }
        _measurements.value = _measurements.value.map { it.copy(argb = flip(it.color).toArgb()) }
        _shapes.value = _shapes.value.map { it.copy(argb = flip(it.color).toArgb()) }
    }

    fun undo() {
        finishTransform()
        _selection.value = null
        val prev = undoStack.removeLastOrNull() ?: return
        redoStack.addLast(snapshot())
        restore(prev)
        _canUndo.value = undoStack.isNotEmpty()
        _canRedo.value = true
        changed()
    }

    fun redo() {
        finishTransform()
        _selection.value = null
        val next = redoStack.removeLastOrNull() ?: return
        undoStack.addLast(snapshot())
        restore(next)
        _canUndo.value = true
        _canRedo.value = redoStack.isNotEmpty()
        changed()
    }

    fun currentContent(): PageContent {
        val m = _layerMeta.value
        return PageContent(
            _strokes.value, _texts.value, _measurements.value, _images.value, _shapes.value,
            layers = m.layers,
            strokeLayers = m.strokeLayers,
            textLayers = m.textLayers,
            photosHidden = m.photosHidden,
            photosLocked = m.photosLocked,
            textLooks = m.textLooks
        )
    }

    override fun onCleared() {
        flush()
        super.onCleared()
    }

    private companion object {
        const val SAVE_DELAY_MS = 600L
        const val MAX_UNDO = 50
    }
}
