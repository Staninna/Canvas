package com.sameerasw.canvas.fork

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import com.sameerasw.canvas.data.TextItem
import com.sameerasw.canvas.fork.projects.Measurement
import com.sameerasw.canvas.fork.projects.PageContent
import com.sameerasw.canvas.fork.projects.PlacedImage
import com.sameerasw.canvas.fork.projects.attachedTo
import com.sameerasw.canvas.fork.projects.moveAttached
import com.sameerasw.canvas.fork.projects.placeNewImage
import com.sameerasw.canvas.model.DrawStroke
import com.sameerasw.canvas.util.GsonProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlacedImageTest {
    private val photo = PlacedImage(1, "photo_a.jpg", 0f, 0f, 1000f, 2000f)

    @Test
    fun firstPhotoOnEmptyPageGoesToOriginAtPixelSize() {
        val img = PageContent().placeNewImage(1, "a.jpg", 1500, 2000, null, null)
        assertEquals(PlacedImage(1, "a.jpg", 0f, 0f, 1500f, 2000f), img)
    }

    @Test
    fun nextPhotoGoesBesideAtTheSameHeight() {
        val content = PageContent(images = listOf(photo))
        val img = content.placeNewImage(2, "b.jpg", 4000, 3000, contentRight = 1000f, contentTop = 0f)
        assertEquals(2000f, img.h, 1e-3f)
        assertEquals(2000f * 4000 / 3000, img.w, 1e-2f)
        assertTrue(img.x > 1000f)
        assertEquals(0f, img.y, 1e-3f)
    }

    @Test
    fun drawingsOnAPhotoMoveAndScaleWithIt() {
        val inside = DrawStroke(listOf(Offset(100f, 100f), Offset(200f, 200f)), Color.Red, width = 4f)
        val outside = DrawStroke(listOf(Offset(900f, 100f), Offset(1200f, 100f)), Color.Red, width = 4f)
        val content = PageContent(
            strokes = listOf(inside, outside),
            texts = listOf(TextItem(id = 7, x = 50f, y = 60f, text = "a", size = 40f)),
            measurements = listOf(Measurement.of(3, Offset(10f, 10f), Offset(500f, 10f), value = "20", width = 3f, labelSize = 30f)),
            images = listOf(photo)
        )
        val attached = content.attachedTo(photo)
        assertEquals(setOf(0), attached.strokes)
        assertEquals(setOf(7L), attached.texts)
        assertEquals(setOf(3L), attached.measurements)

        // Move by (+5000, +100) and make it twice as big
        val to = photo.copy(x = 5000f, y = 100f, w = 2000f, h = 4000f)
        val moved = content.moveAttached(attached, photo, to)
        assertEquals(listOf(Offset(5200f, 300f), Offset(5400f, 500f)), moved.strokes[0].points)
        assertEquals(8f, moved.strokes[0].width, 1e-4f)
        assertEquals(outside, moved.strokes[1])
        assertEquals(5100f, moved.texts[0].x, 1e-3f)
        assertEquals(80f, moved.texts[0].size, 1e-3f)
        val m = moved.measurements[0]
        assertEquals(Offset(5020f, 120f), m.start)
        assertEquals(Offset(6000f, 120f), m.end)
        assertEquals(60f, m.labelSize, 1e-3f)
        assertEquals("20", m.value)
    }

    @Test
    fun imagesRoundTripAndBadOnesAreDropped() {
        val gson = GsonProvider.create()
        val content = PageContent(images = listOf(photo, photo.copy(id = 2, x = 1100f)))
        val back = gson.fromJson(gson.toJson(content), PageContent::class.java).sanitized()
        assertEquals(content.images, back.images)
        assertEquals("photo_a.jpg", back.coverPhoto)

        val bad = gson.fromJson(
            """{"images":[{"file":"","w":10,"h":10},{"file":"x.jpg","w":0,"h":5},{"file":"ok.jpg","w":3,"h":4}]}""",
            PageContent::class.java
        ).sanitized()
        assertEquals(listOf("ok.jpg"), bad.images.map { it.file })

        // Pages saved before photos were a list have no "images" at all
        val old = gson.fromJson("""{"strokes":[],"texts":[],"measurements":[]}""", PageContent::class.java).sanitized()
        assertTrue(old.images.isEmpty())
    }

    @Test
    fun nullPointsInSavedJsonAreDroppedNotCrashing() {
        val gson = GsonProvider.create()
        val json = """{"strokes":[{"points":[{"x":1,"y":2},null],"width":3},{"points":[{"x":1,"y":2},{"x":3,"y":4}],"width":3,"stylusPoints":[null]}]}"""
        val content = gson.fromJson(json, PageContent::class.java).sanitized()
        assertEquals(1, content.strokes.size)
        assertEquals(null, content.strokes.single().stylusPoints)
    }
}
