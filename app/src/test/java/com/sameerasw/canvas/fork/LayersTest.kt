package com.sameerasw.canvas.fork

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import com.sameerasw.canvas.data.TextItem
import com.sameerasw.canvas.fork.projects.ItemRef
import com.sameerasw.canvas.fork.projects.Layer
import com.sameerasw.canvas.fork.projects.Measurement
import com.sameerasw.canvas.fork.projects.PageContent
import com.sameerasw.canvas.fork.projects.PlacedImage
import com.sameerasw.canvas.fork.projects.Similarity
import com.sameerasw.canvas.fork.projects.canEdit
import com.sameerasw.canvas.fork.projects.countOn
import com.sameerasw.canvas.fork.projects.duplicateItem
import com.sameerasw.canvas.fork.projects.minusStrokes
import com.sameerasw.canvas.fork.projects.plusStroke
import com.sameerasw.canvas.fork.projects.plusText
import com.sameerasw.canvas.fork.projects.removeItem
import com.sameerasw.canvas.fork.projects.removeLayer
import com.sameerasw.canvas.fork.projects.renderView
import com.sameerasw.canvas.fork.projects.strokeLayer
import com.sameerasw.canvas.fork.projects.textLayer
import com.sameerasw.canvas.fork.projects.transformItem
import com.sameerasw.canvas.model.DrawStroke
import com.sameerasw.canvas.model.ShapeType
import com.sameerasw.canvas.util.GsonProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LayersTest {
    private fun stroke(x: Float, shape: ShapeType? = null) =
        DrawStroke(listOf(Offset(x, 0f), Offset(x + 40f, 20f)), Color.Black, width = 2f, shapeType = shape)

    private val a = stroke(0f)
    private val b = stroke(100f)
    private val c = stroke(200f, ShapeType.RECTANGLE)
    private val seams = Layer(1L, "Seams")
    private val notes = Layer(2L, "Notes")

    /** Bottom layer 0 holds a and c, "Seams" holds b, "Notes" holds a text and a measurement. */
    private val page = PageContent(
        strokes = listOf(a, b, c),
        texts = listOf(TextItem(id = 7, x = 5f, y = 5f, text = "hi", size = 40f)),
        measurements = listOf(Measurement.of(9, Offset(0f, 0f), Offset(100f, 0f), value = "10").copy(layer = 2L)),
        images = listOf(PlacedImage(id = 1, file = "photo_x.jpg", x = 0f, y = 0f, w = 100f, h = 100f)),
        layers = listOf(Layer.DEFAULT, seams, notes),
        strokeLayers = listOf(0L, 1L, 0L),
        textLayers = mapOf("7" to 2L)
    )

    @Test
    fun oldPagesHaveOneLayerWithEverythingOnIt() {
        val old = GsonProvider.create().fromJson(
            """{"strokes":[{"points":[{"x":0,"y":0},{"x":5,"y":5}],"color":-16777216,"width":2}],
               "texts":[{"id":3,"x":1,"y":1,"text":"t","size":20}]}""",
            PageContent::class.java
        ).sanitized()
        assertEquals(listOf(Layer.DEFAULT), old.layers)
        assertEquals(listOf(0L), old.strokeLayers)
        assertEquals(0L, old.textLayer(3))
        assertTrue(old.canEdit(ItemRef.Stroke(0)))
        assertEquals(old.strokes, old.renderView().strokes)
    }

    @Test
    fun layersSurviveSaveAndLoad() {
        val gson = GsonProvider.create()
        val back = gson.fromJson(gson.toJson(page), PageContent::class.java).sanitized()
        assertEquals(page.layers, back.layers)
        assertEquals(page.strokeLayers, back.strokeLayers)
        assertEquals(2L, back.textLayer(7))
        assertEquals(2L, back.measurements.single().layer)
    }

    @Test
    fun unreadableStrokesTakeTheirLayerWithThem() {
        // The first stroke has no points: dropping it must not shift b and c onto other layers
        val json = GsonProvider.create().toJson(page).replaceFirst(Regex("\"points\":\\[[^\\]]*\\]"), "\"points\":null")
        val loaded = GsonProvider.create().fromJson(json, PageContent::class.java).sanitized()
        assertEquals(2, loaded.strokes.size)
        assertEquals(listOf(1L, 0L), loaded.strokeLayers)
    }

    @Test
    fun unknownLayerIdsFallToTheBottomLayer() {
        val odd = page.copy(strokeLayers = listOf(0L, 42L, 0L), textLayers = mapOf("7" to 99L)).sanitized()
        assertEquals(0L, odd.strokeLayer(1))
        assertEquals(0L, odd.textLayer(7))
    }

    @Test
    fun hiddenLayersAreNotDrawnAndLayersDrawInOrder() {
        val moved = page.copy(layers = listOf(seams, Layer.DEFAULT, notes))
        // Seams is now at the bottom: b is drawn first
        assertEquals(listOf(b, a, c), moved.renderView().strokes)
        val hidden = page.copy(layers = listOf(Layer.DEFAULT, seams.copy(hidden = true), notes.copy(hidden = true)), photosHidden = true)
        val view = hidden.renderView()
        assertEquals(listOf(a, c), view.strokes)
        assertTrue(view.texts.isEmpty())
        assertTrue(view.measurements.isEmpty())
        assertTrue(view.images.isEmpty())
        // The view keeps its stroke layers lined up
        assertEquals(listOf(0L, 0L), view.strokeLayers)
    }

    @Test
    fun lockedOrHiddenItemsCannotBeEdited() {
        val locked = page.copy(layers = listOf(Layer.DEFAULT, seams.copy(locked = true), notes.copy(hidden = true)), photosLocked = true)
        assertTrue(locked.canEdit(ItemRef.Stroke(0)))
        assertFalse(locked.canEdit(ItemRef.Stroke(1)))
        assertFalse(locked.canEdit(ItemRef.Text(7)))
        assertFalse(locked.canEdit(ItemRef.Measure(9)))
        assertFalse(locked.canEdit(ItemRef.Image(1)))
        assertTrue(page.canEdit(ItemRef.Image(1)))
    }

    @Test
    fun addingAndRemovingKeepsStrokesOnTheirLayers() {
        val d = stroke(300f)
        val added = page.plusStroke(d, 2L)
        assertEquals(2L, added.strokeLayer(3))
        val removed = added.minusStrokes(setOf(0))
        assertEquals(listOf(b, c, d), removed.strokes)
        assertEquals(listOf(1L, 0L, 2L), removed.strokeLayers)
        val viaItem = page.removeItem(ItemRef.Stroke(1))
        assertEquals(listOf(0L, 0L), viaItem.strokeLayers)
        val t = page.plusText(TextItem(id = 8, x = 0f, y = 0f, text = "x", size = 10f), 1L)
        assertEquals(1L, t.textLayer(8))
    }

    @Test
    fun copiesAndTurnedShapesStayOnTheirLayer() {
        val (dup, ref) = page.duplicateItem(ItemRef.Stroke(1), Offset(10f, 10f), 50)
        assertEquals(1L, dup.strokeLayer((ref as ItemRef.Stroke).index))
        val onSeams = page.copy(strokeLayers = listOf(0L, 0L, 1L))
        val (turned, shapeRef) = onSeams.transformItem(ItemRef.Stroke(2), Similarity(Offset(220f, 10f), rotate = 30f), 77)
        assertEquals(ItemRef.Shape(77), shapeRef)
        assertEquals(1L, turned.shapes.single().layer)
        assertEquals(listOf(0L, 0L), turned.strokeLayers)
    }

    @Test
    fun deletingALayerTakesItsItemsAndKeepsTheLast() {
        val gone = page.removeLayer(2L)
        assertEquals(listOf(Layer.DEFAULT, seams), gone.layers)
        assertTrue(gone.texts.isEmpty())
        assertTrue(gone.measurements.isEmpty())
        assertEquals(3, gone.strokes.size)
        val gone2 = gone.removeLayer(0L)
        assertEquals(listOf(b), gone2.strokes)
        assertEquals(listOf(1L), gone2.strokeLayers)
        // The last layer stays
        assertEquals(gone2, gone2.removeLayer(1L))
        assertEquals(2, page.countOn(0L))
        assertEquals(2, page.countOn(2L))
    }
}
