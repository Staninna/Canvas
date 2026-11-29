package com.sameerasw.canvas.fork

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import com.sameerasw.canvas.fork.projects.MeasureFormat
import com.sameerasw.canvas.fork.projects.MeasureUnit
import com.sameerasw.canvas.fork.projects.Measurement
import com.sameerasw.canvas.fork.projects.PageContent
import com.sameerasw.canvas.fork.projects.toUpstreamModel
import com.sameerasw.canvas.fork.ui.CanvasViewportState
import com.sameerasw.canvas.model.DrawStroke
import com.sameerasw.canvas.model.ShapeType
import com.sameerasw.canvas.util.GsonProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MeasurementTest {

    @Test
    fun parsesNotedValues() {
        assertEquals(72.0, MeasureFormat.parse("72")!!, 1e-9)
        assertEquals(72.5, MeasureFormat.parse(" 72.5 ")!!, 1e-9)
        assertEquals(72.5, MeasureFormat.parse("72,5")!!, 1e-9)
        assertEquals(28.5, MeasureFormat.parse("28 1/2")!!, 1e-9)
        assertEquals(0.75, MeasureFormat.parse("3/4")!!, 1e-9)
        assertNull(MeasureFormat.parse(""))
        assertNull(MeasureFormat.parse("a hand"))
        assertNull(MeasureFormat.parse("1/0"))
    }

    @Test
    fun formatsLabels() {
        val m = Measurement(label = " Waist ", value = "72", unit = "cm")
        assertEquals("72 cm", m.valueText)
        assertEquals("Waist · 72 cm", m.displayText)
        assertEquals("72 cm", m.copy(label = "").displayText)
        assertEquals("Waist", m.copy(value = "  ").displayText)
        assertEquals("28 1/2 in", Measurement(value = "28  1/2", unit = "in").valueText)
        assertEquals(MeasureUnit.CM, MeasureUnit.fromKey("nonsense"))
        assertEquals("45", MeasureFormat.number(45.0))
        assertEquals("45.3", MeasureFormat.number(45.26))
    }

    @Test
    fun estimatesFromEarlierMeasurementInSameUnit() {
        val ref = Measurement.of(0, Offset(0f, 0f), Offset(200f, 0f), value = "10", unit = "cm")
        val inches = Measurement.of(0, Offset(0f, 0f), Offset(100f, 0f), value = "1", unit = "in")
        assertEquals(15.0, MeasureFormat.estimate(300f, MeasureUnit.CM, listOf(ref, inches))!!, 1e-6)
        assertEquals(3.0, MeasureFormat.estimate(300f, MeasureUnit.INCH, listOf(ref, inches))!!, 1e-6)
        assertNull(MeasureFormat.estimate(300f, MeasureUnit.MM, listOf(ref, inches)))
        assertNull(MeasureFormat.estimate(300f, MeasureUnit.CM, listOf(ref.copy(value = "?"))))
    }

    @Test
    fun pageContentRoundTripsAndToleratesOldJson() {
        val gson = GsonProvider.create()
        val content = PageContent(
            strokes = listOf(DrawStroke(listOf(Offset(1f, 2f), Offset(3f, 4f)), Color.Red, width = 5f)),
            measurements = listOf(Measurement.of(7, Offset(1f, 1f), Offset(9f, 1f), label = "Hip", value = "98", color = Color.Blue))
        )
        val json = gson.toJson(content)
        // Saved as plain numbers: readable and independent of Compose's value packing
        assertTrue(json.contains("\"x2\":9.0") && json.contains("\"argb\":"))
        val back = gson.fromJson(json, PageContent::class.java).sanitized()
        assertEquals(content.measurements, back.measurements)
        assertEquals(Color.Blue, back.measurements.single().color)
        assertEquals(content.strokes.first().points, back.strokes.first().points)

        // JSON from before measurements existed, and explicit nulls
        val old = gson.fromJson("""{"strokes":[],"texts":[]}""", PageContent::class.java).sanitized()
        assertTrue(old.measurements.isEmpty())
        val nulls = gson.fromJson("""{"strokes":null,"texts":null,"measurements":[{"value":"3"}]}""", PageContent::class.java).sanitized()
        assertTrue(nulls.strokes.isEmpty())
        assertEquals("3 cm", nulls.measurements.single().valueText)
    }

    @Test
    fun exportFlattensMeasurementsIntoLinesAndText() {
        val m = Measurement.of(1, Offset(0f, 0f), Offset(100f, 0f), label = "Waist", value = "72", color = Color.Red)
        val model = PageContent(measurements = listOf(m)).toUpstreamModel("file:///photo.jpg")
        assertEquals(3, model.strokes.size) // line + two end ticks
        assertTrue(model.strokes.all { it.shapeType == ShapeType.LINE && it.color == Color.Red })
        assertEquals("Waist · 72 cm", model.texts.single().text)
        assertEquals("file:///photo.jpg", model.backgroundImageUri)
    }

    @Test
    fun fitHomeCentersPhotoBetweenToolbars() {
        val v = CanvasViewportState()
        // 2000x1000 photo on a 1000x2000 view with 200 top, 300 bottom, 0 side
        v.fitHome(2000f, 1000f, 1000f, 2000f, top = 200f, bottom = 300f, side = 0f)
        assertEquals(0.5f, v.scale, 1e-6f)
        assertEquals(0f, v.offsetX, 1e-3f)
        assertEquals(200f + (1500f - 500f) / 2f, v.offsetY, 1e-3f)
        assertEquals(100, v.zoomPercent)
        assertTrue(!v.isTransformed)
        v.panBy(Offset(10f, 0f))
        assertTrue(v.isTransformed)
    }
}
