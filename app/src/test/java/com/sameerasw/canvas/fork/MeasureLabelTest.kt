package com.sameerasw.canvas.fork

import androidx.compose.ui.geometry.Offset
import com.sameerasw.canvas.fork.ui.MeasureLabel
import com.sameerasw.canvas.fork.ui.PageRenderer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MeasureLabelTest {
    private val w = 200f
    private val h = 40f
    private val line = 4f
    private val tick = 12f

    @Test
    fun longLineKeepsLabelOnTheMiddle() {
        val p = MeasureLabel.place(Offset(0f, 100f), Offset(600f, 100f), w, h, line, tick)
        assertFalse(p.beside)
        assertEquals(Offset(300f, 100f), p.center)
        assertEquals(0f, p.angleDeg, 1e-4f)
    }

    @Test
    fun shortLineMovesLabelBesideSoLineAndTicksStayVisible() {
        val a = Offset(100f, 100f)
        val b = Offset(220f, 100f) // shorter than the label
        val p = MeasureLabel.place(a, b, w, h, line, tick)
        assertTrue(p.beside)
        assertTrue("label is above the line", p.center.y < 100f)
        // Nothing of the line or its ticks is under the label
        for (i in 0..20) {
            val x = a.x + (b.x - a.x) * i / 20f
            assertFalse(p.contains(Offset(x, 100f)))
            assertFalse(p.contains(Offset(x, 100f - tick)))
        }
        assertTrue(PageRenderer.distanceToSegment(p.center, a, b) >= h / 2f + tick)
    }

    @Test
    fun justTooShortAlsoMovesBeside() {
        // The label would fit but leave no visible line past its ends
        val p = MeasureLabel.place(Offset(0f, 0f), Offset(w + 10f, 0f), w, h, line, tick)
        assertTrue(p.beside)
    }

    @Test
    fun labelIsNeverUpsideDownAndContainsItsCenter() {
        listOf(
            Offset(0f, 0f) to Offset(-300f, 10f),
            Offset(0f, 0f) to Offset(0f, 500f),
            Offset(0f, 0f) to Offset(0f, -500f),
            Offset(0f, 0f) to Offset(-40f, -40f)
        ).forEach { (a, b) ->
            val p = MeasureLabel.place(a, b, w, h, line, tick)
            assertTrue(p.angleDeg > -90f - 1e-3f && p.angleDeg <= 90f + 1e-3f)
            assertTrue(p.contains(p.center))
            assertEquals(4, p.corners().size)
        }
    }

    @Test
    fun rotatedContainsMatchesCorners() {
        val p = MeasureLabel.place(Offset(0f, 0f), Offset(30f, 30f), w, h, line, tick)
        p.corners().forEach { c ->
            // Pull each corner a little toward the center: inside
            val inside = Offset(c.x + (p.center.x - c.x) * 0.05f, c.y + (p.center.y - c.y) * 0.05f)
            assertTrue(p.contains(inside))
            // Push it outward: outside
            val outside = Offset(c.x + (c.x - p.center.x) * 0.2f, c.y + (c.y - p.center.y) * 0.2f)
            assertFalse(p.contains(outside))
        }
    }
}
