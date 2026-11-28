package com.sameerasw.canvas.fork

import androidx.compose.ui.geometry.Offset
import com.sameerasw.canvas.fork.projects.PageContent
import com.sameerasw.canvas.fork.projects.PlacedImage
import com.sameerasw.canvas.fork.projects.RotatedShape
import com.sameerasw.canvas.fork.projects.attachedTo
import com.sameerasw.canvas.fork.projects.moveAttached
import com.sameerasw.canvas.fork.projects.toUpstreamModel
import com.sameerasw.canvas.fork.ui.CanvasViewportState
import com.sameerasw.canvas.fork.ui.MeasureLabel
import com.sameerasw.canvas.util.GsonProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class RotationTest {
    private fun near(a: Offset, b: Offset, eps: Float = 1e-2f) =
        assertTrue("$a != $b", abs(a.x - b.x) < eps && abs(a.y - b.y) < eps)

    @Test
    fun screenAndWorldStayInverseWhenTurned() {
        val v = CanvasViewportState()
        v.beginGesture()
        // A deliberate 50 degree twist around (500, 500) while zooming 2x
        repeat(10) { v.transform(Offset(500f, 500f), Offset.Zero, if (it == 0) 2f else 1f, 5f) }
        assertTrue(v.isRotated)
        assertEquals(38f, v.rotation, 0.01f) // 50 minus the 12 degree start threshold
        listOf(Offset(0f, 0f), Offset(123f, -45f), Offset(1000f, 2000f)).forEach { w ->
            near(w, v.toWorld(v.toScreen(w)))
        }
        // The page point under the fingers stayed under them
        near(Offset(500f, 500f), v.toScreen(Offset(500f, 500f)))
    }

    @Test
    fun smallTwistWhileZoomingDoesNotTurn() {
        val v = CanvasViewportState()
        v.beginGesture()
        repeat(5) { v.transform(Offset(100f, 100f), Offset.Zero, 1.05f, 2f) }
        assertFalse(v.isRotated)
    }

    @Test
    fun turnSnapsToQuarterTurns() {
        val v = CanvasViewportState()
        v.beginGesture()
        v.transform(Offset.Zero, Offset.Zero, 1f, 12f + 88f) // 88 degrees after the threshold
        assertEquals(90f, v.rotation, 1e-3f)
        v.beginGesture()
        v.transform(Offset.Zero, Offset.Zero, 1f, 12f + 95f) // 185 -> normalized
        assertEquals(-175f, v.rotation, 1e-3f)
    }

    @Test
    fun turnedShapeGeometry() {
        val sh = RotatedShape(1, "RECTANGLE", cx = 100f, cy = 100f, w = 40f, h = 20f, angle = 90f)
        val c = sh.corners()
        // Turned a quarter: the 40-wide side now runs vertically
        near(Offset(110f, 80f), c[0])
        near(Offset(110f, 120f), c[1])
        assertTrue(sh.hit(Offset(100f, 118f), 0f))
        assertFalse(sh.hit(Offset(118f, 100f), 0f))
        assertEquals(3, sh.copy(type = "TRIANGLE").outline().size)
    }

    @Test
    fun turnedShapesSaveMoveAndExport() {
        val gson = GsonProvider.create()
        val sh = RotatedShape(5, "TRIANGLE", 50f, 50f, 20f, 10f, 30f, 0xFFFF0000.toInt(), 3f, true)
        val content = PageContent(shapes = listOf(sh))
        val back = gson.fromJson(gson.toJson(content), PageContent::class.java).sanitized()
        assertEquals(content.shapes, back.shapes)
        assertFalse(back.isEmpty)

        val img = PlacedImage(1, "photo_x.jpg", 0f, 0f, 100f, 100f)
        val att = content.copy(images = listOf(img)).attachedTo(img)
        assertEquals(setOf(5L), att.shapes)
        val moved = content.moveAttached(att, img, img.copy(x = 200f, w = 200f, h = 200f))
        assertEquals(300f, moved.shapes[0].cx, 1e-3f)
        assertEquals(40f, moved.shapes[0].w, 1e-3f)
        assertEquals(30f, moved.shapes[0].angle, 1e-3f)

        // .canvas export: the outline as lines
        assertEquals(3, content.toUpstreamModel(null).strokes.size)
    }

    @Test
    fun labelStaysUprightOnScreenWhenCanvasIsTurned() {
        // A horizontal line on a canvas turned upside down reads upside down unless flipped
        val p = MeasureLabel.place(Offset(0f, 0f), Offset(500f, 0f), 100f, 20f, 2f, 6f, viewRotation = 180f)
        val onScreen = ((p.angleDeg + 180f) % 360f + 360f) % 360f
        assertTrue("screen angle $onScreen", onScreen <= 90f + 1e-3f || onScreen >= 270f - 1e-3f)
        val q = MeasureLabel.place(Offset(0f, 0f), Offset(0f, 500f), 100f, 20f, 2f, 6f, viewRotation = 90f)
        val onScreenQ = ((q.angleDeg + 90f) % 360f + 360f) % 360f
        assertTrue("screen angle $onScreenQ", onScreenQ <= 90f + 1e-3f || onScreenQ >= 270f - 1e-3f)
    }
}
