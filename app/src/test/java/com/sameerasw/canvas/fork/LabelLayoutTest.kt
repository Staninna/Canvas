package com.sameerasw.canvas.fork

import androidx.compose.ui.geometry.Offset
import com.sameerasw.canvas.fork.projects.MeasureFormat
import com.sameerasw.canvas.fork.projects.MeasureUnit
import com.sameerasw.canvas.fork.projects.Measurement
import com.sameerasw.canvas.fork.projects.PageContent
import com.sameerasw.canvas.fork.projects.toUpstreamModel
import com.sameerasw.canvas.fork.ui.MeasureLabel
import com.sameerasw.canvas.util.GsonProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LabelLayoutTest {
    private val w = 120f
    private val h = 30f

    private fun cands(a: Offset, b: Offset) = MeasureLabel.candidates(a, b, w, h, 3f, 8f)

    @Test
    fun crossingLinesGetSeparateLabels() {
        // Two long lines crossing in the middle, like an X: both would put their label at the center
        val x1 = cands(Offset(0f, 0f), Offset(600f, 600f))
        val x2 = cands(Offset(600f, 0f), Offset(0f, 600f))
        assertTrue(MeasureLabel.overlaps(x1.first(), x2.first()))
        val layout = MeasureLabel.layout(listOf(1 to x1, 2 to x2), emptyList(), 0f, 2f)
        assertFalse(MeasureLabel.overlaps(layout.getValue(1), layout.getValue(2)))
    }

    @Test
    fun manyLinesFromOnePointStayApart() {
        // A fan of lines from one bottom point, like the screenshot
        val tip = Offset(300f, 900f)
        val tops = listOf(Offset(0f, 0f), Offset(200f, 0f), Offset(400f, 0f), Offset(600f, 0f))
        val inputs = tops.mapIndexed { i, t -> i to cands(t, tip) }
        val dots = tops + tip
        val layout = MeasureLabel.layout(inputs, dots, 10f, 2f)
        val placed = layout.values.toList()
        for (i in placed.indices) for (j in i + 1 until placed.size) {
            assertFalse("labels $i and $j overlap", MeasureLabel.overlaps(placed[i], placed[j]))
        }
        placed.forEach { p -> dots.forEach { d -> assertFalse(MeasureLabel.coversCircle(p, d, 10f)) } }
    }

    @Test
    fun aLabelAvoidsAnotherLinesEndDot() {
        val c = cands(Offset(0f, 0f), Offset(400f, 0f))
        // Another line ends right where the label would sit
        val layout = MeasureLabel.layout(listOf(1 to c), listOf(Offset(200f, 0f)), 12f, 0f)
        assertFalse(MeasureLabel.coversCircle(layout.getValue(1), Offset(200f, 0f), 12f))
    }

    @Test
    fun linesAreNotMeasurements() {
        val line = Measurement.of(1, Offset(0f, 0f), Offset(10f, 0f), label = "Choice 1", value = "5", kind = Measurement.KIND_LINE, arrow = true)
        assertTrue(line.isLine)
        assertEquals("Choice 1", line.displayText) // no value shown for a line
        val ref = Measurement.of(2, Offset(0f, 0f), Offset(10f, 0f), value = "5")
        assertNull(MeasureFormat.estimate(20f, MeasureUnit.CM, listOf(line)))
        assertEquals(10.0, MeasureFormat.estimate(20f, MeasureUnit.CM, listOf(ref))!!, 1e-6)
        // Export: an arrow line becomes an upstream arrow, a measurement a line with end ticks
        val model = PageContent(measurements = listOf(line)).toUpstreamModel(null)
        assertTrue(model.strokes.single().isArrow)
        assertEquals("Choice 1", model.texts.single().text)
    }

    @Test
    fun oldMeasurementsStayMeasurements() {
        val gson = GsonProvider.create()
        val old = gson.fromJson("""{"measurements":[{"id":3,"x2":5,"value":"7"}]}""", PageContent::class.java).sanitized()
        assertFalse(old.measurements.single().isLine)
        assertEquals("7 cm", old.measurements.single().displayText)
        val weird = gson.fromJson("""{"measurements":[{"id":3,"kind":"banana"}]}""", PageContent::class.java).sanitized()
        assertFalse(weird.measurements.single().isLine)
    }
}
