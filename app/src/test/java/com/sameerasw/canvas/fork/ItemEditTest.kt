package com.sameerasw.canvas.fork

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import com.sameerasw.canvas.data.TextItem
import com.sameerasw.canvas.fork.projects.ItemRef
import com.sameerasw.canvas.fork.projects.Measurement
import com.sameerasw.canvas.fork.projects.PageContent
import com.sameerasw.canvas.fork.projects.RotatedShape
import com.sameerasw.canvas.fork.projects.Similarity
import com.sameerasw.canvas.fork.projects.duplicateItem
import com.sameerasw.canvas.fork.projects.has
import com.sameerasw.canvas.fork.projects.recolorItem
import com.sameerasw.canvas.fork.projects.removeItem
import com.sameerasw.canvas.fork.projects.transformItem
import com.sameerasw.canvas.model.DrawStroke
import com.sameerasw.canvas.model.ShapeType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ItemEditTest {
    private fun near(a: Offset, b: Offset) = assertTrue("$a != $b", abs(a.x - b.x) < 1e-2f && abs(a.y - b.y) < 1e-2f)

    private val pen = DrawStroke(listOf(Offset(0f, 0f), Offset(10f, 0f)), Color.Black, width = 2f)
    private val rect = DrawStroke(listOf(Offset(0f, 0f), Offset(40f, 20f)), Color.Red, width = 3f, shapeType = ShapeType.RECTANGLE, isFilled = true)
    private val text = TextItem(id = 7, x = 5f, y = 5f, text = "hi", size = 40f)
    private val meas = Measurement.of(9, Offset(0f, 0f), Offset(100f, 0f), "W", "10")
    private val shape = RotatedShape(11, "TRIANGLE", 50f, 50f, 20f, 10f, 30f)
    private val page = PageContent(strokes = listOf(pen, rect), texts = listOf(text), measurements = listOf(meas), shapes = listOf(shape))

    @Test
    fun moveScaleTurnPenStroke() {
        val t = Similarity(pivot = Offset(5f, 0f), translate = Offset(100f, 0f), scale = 2f, rotate = 90f)
        val (out, ref) = page.transformItem(ItemRef.Stroke(0), t, 99)
        assertEquals(ItemRef.Stroke(0), ref)
        near(Offset(105f, -10f), out.strokes[0].points[0])
        near(Offset(105f, 10f), out.strokes[0].points[1])
        assertEquals(4f, out.strokes[0].width, 1e-4f)
        assertEquals(rect, out.strokes[1])
    }

    @Test
    fun turningALevelRectangleMakesATurnedShape() {
        val (out, ref) = page.transformItem(ItemRef.Stroke(1), Similarity(Offset(20f, 10f), rotate = 45f), 99)
        assertEquals(ItemRef.Shape(99), ref)
        assertEquals(1, out.strokes.size)
        val sh = out.shapes.first { it.id == 99L }
        assertEquals(45f, sh.angle, 1e-4f)
        assertEquals(40f, sh.w, 1e-4f)
        assertEquals(20f, sh.h, 1e-4f)
        assertTrue(sh.filled)
        near(Offset(20f, 10f), sh.center)
        // Only moving it keeps it a level rectangle
        val (moved, ref2) = page.transformItem(ItemRef.Stroke(1), Similarity(Offset.Zero, translate = Offset(5f, 5f)), 99)
        assertEquals(ItemRef.Stroke(1), ref2)
        assertEquals(ShapeType.RECTANGLE, moved.strokes[1].shapeType)
    }

    @Test
    fun textStaysLevelButMovesAndScales() {
        val (out, _) = page.transformItem(ItemRef.Text(7), Similarity(Offset(5f, 5f), Offset(10f, 0f), 2f, rotate = 90f), 99)
        val t = out.texts.single()
        assertEquals(15f, t.x, 1e-4f)
        assertEquals(5f, t.y, 1e-4f)
        assertEquals(80f, t.size, 1e-4f)
    }

    @Test
    fun measurementAndShapeTurn() {
        val (m, _) = page.transformItem(ItemRef.Measure(9), Similarity(Offset(50f, 0f), rotate = 90f), 99)
        near(Offset(50f, -50f), m.measurements.single().start)
        near(Offset(50f, 50f), m.measurements.single().end)
        assertEquals("10", m.measurements.single().value)
        val (s, _) = page.transformItem(ItemRef.Shape(11), Similarity(Offset(50f, 50f), scale = 2f, rotate = 15f), 99)
        assertEquals(45f, s.shapes.single().angle, 1e-4f)
        assertEquals(40f, s.shapes.single().w, 1e-4f)
    }

    @Test
    fun deleteDuplicateRecolor() {
        assertFalse(page.removeItem(ItemRef.Text(7)).has(ItemRef.Text(7)))
        assertEquals(1, page.removeItem(ItemRef.Stroke(0)).strokes.size)
        val (dup, ref) = page.duplicateItem(ItemRef.Stroke(0), Offset(3f, 4f), 1234)
        assertEquals(ItemRef.Stroke(2), ref)
        near(Offset(3f, 4f), dup.strokes[2].points[0])
        val (dupM, refM) = page.duplicateItem(ItemRef.Measure(9), Offset(1f, 1f), 1234)
        assertEquals(ItemRef.Measure(1234), refM)
        assertEquals(2, dupM.measurements.size)
        val green = Color(0xFF00FF00)
        assertEquals(green, page.recolorItem(ItemRef.Shape(11), green).shapes.single().color)
        assertEquals(green, page.recolorItem(ItemRef.Text(7), green).texts.single().color)
        assertFalse(page.has(ItemRef.Stroke(5)))
    }
}
