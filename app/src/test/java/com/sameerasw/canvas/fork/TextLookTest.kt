package com.sameerasw.canvas.fork

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import com.sameerasw.canvas.data.TextItem
import com.sameerasw.canvas.fork.projects.ItemRef
import com.sameerasw.canvas.fork.projects.Layer
import com.sameerasw.canvas.fork.projects.PageContent
import com.sameerasw.canvas.fork.projects.Similarity
import com.sameerasw.canvas.fork.projects.TextLook
import com.sameerasw.canvas.fork.projects.duplicateItem
import com.sameerasw.canvas.fork.projects.plusText
import com.sameerasw.canvas.fork.projects.removeItem
import com.sameerasw.canvas.fork.projects.removeLayer
import com.sameerasw.canvas.fork.projects.renderView
import com.sameerasw.canvas.fork.projects.textLook
import com.sameerasw.canvas.fork.projects.toUpstreamModel
import com.sameerasw.canvas.fork.projects.transformItem
import com.sameerasw.canvas.fork.projects.withTextLook
import com.sameerasw.canvas.util.GsonProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class TextLookTest {
    private val hi = TextItem(id = 7, x = 100f, y = 50f, text = "hi", size = 40f, color = Color.Black)
    private val page = PageContent(texts = listOf(hi))

    @Test
    fun turningTextMovesItsCornerAndAddsTheAngle() {
        val pivot = Offset(120f, 70f)
        val (turned, ref) = page.transformItem(ItemRef.Text(7), Similarity(pivot, rotate = 90f), 1)
        assertEquals(ItemRef.Text(7), ref)
        val t = turned.texts.single()
        // The top-left corner goes a quarter turn around the pivot
        assertEquals(140f, t.x, 0.01f)
        assertEquals(50f, t.y, 0.01f)
        assertEquals(90f, turned.textLook(7).angle, 0.01f)
        // A point of the box keeps its place on the text: (20, 20) in its own frame was the pivot
        val a = Math.toRadians(90.0)
        val local = Offset(20f, 20f)
        val back = Offset(t.x + local.x * cos(a).toFloat() - local.y * sin(a).toFloat(), t.y + local.x * sin(a).toFloat() + local.y * cos(a).toFloat())
        assertEquals(pivot.x, back.x, 0.01f)
        assertEquals(pivot.y, back.y, 0.01f)
        // Turning further keeps the angle small, and scaling grows the size
        val (again, _) = turned.transformItem(ItemRef.Text(7), Similarity(pivot, rotate = 200f, scale = 2f), 1)
        assertEquals(-70f, again.textLook(7).angle, 0.01f)
        assertEquals(80f, again.texts.single().size, 0.01f)
    }

    @Test
    fun plainLooksLeaveNoEntryAndLooksSurviveSaving() {
        assertTrue(page.withTextLook(7, TextLook()).textLooks.isEmpty())
        val styled = page.withTextLook(7, TextLook(angle = 370f, bold = true, align = "center", background = TextLook.BG_BOX))
        assertEquals(10f, styled.textLook(7).angle, 0.01f)
        val gson = GsonProvider.create()
        val back = gson.fromJson(gson.toJson(styled), PageContent::class.java).sanitized()
        assertEquals(styled.textLooks, back.textLooks)
        assertEquals(styled.textLook(7), back.renderView().textLook(7))
        // Pages from before text looks read as plain
        val old = gson.fromJson("""{"texts":[{"id":7,"x":1,"y":1,"text":"t","size":20}]}""", PageContent::class.java).sanitized()
        assertEquals(TextLook(), old.textLook(7))
        // Broken values fall back, and looks of texts that are gone are dropped
        val broken = gson.fromJson(
            """{"texts":[{"id":7,"x":1,"y":1,"text":"t","size":20}],
               "textLooks":{"7":{"angle":5,"align":"middle","background":null,"font":"comic"},"8":{"bold":true},"9":null}}""",
            PageContent::class.java
        ).sanitized()
        assertEquals(TextLook(angle = 5f), broken.textLook(7))
        assertEquals(setOf("7"), broken.textLooks.keys)
    }

    @Test
    fun fontsAndStylesSurviveSaving() {
        val look = TextLook(font = TextLook.FONT_SERIF, italic = true, underline = true, strike = true, bold = true)
        val styled = page.withTextLook(7, look)
        val gson = GsonProvider.create()
        assertEquals(look, gson.fromJson(gson.toJson(styled), PageContent::class.java).sanitized().textLook(7))
        // Looks saved before fonts existed read as the hand-written font, no extra styles
        val older = gson.fromJson("""{"angle":12,"bold":true}""", TextLook::class.java).sanitized()
        assertEquals(TextLook(angle = 12f, bold = true), older)
    }

    @Test
    fun copiesDeletesAndLayersKeepLooksInStep() {
        val look = TextLook(angle = 30f, bold = true)
        val styled = page.withTextLook(7, look)
        val (dup, ref) = styled.duplicateItem(ItemRef.Text(7), Offset(10f, 10f), 8)
        assertEquals(ItemRef.Text(8), ref)
        assertEquals(look, dup.textLook(8))
        assertEquals(setOf("8"), dup.removeItem(ItemRef.Text(7)).textLooks.keys)
        val layered = PageContent(layers = listOf(Layer.DEFAULT, Layer(1L, "Notes")))
            .plusText(hi, 0L, look)
            .plusText(hi.copy(id = 9), 1L, look)
        assertEquals(setOf("7"), layered.removeLayer(1L).textLooks.keys)
    }

    @Test
    fun linesOfTextBecomeSeparateUpstreamTexts() {
        val model = page.copy(texts = listOf(hi.copy(text = "Front\n\nBack"))).toUpstreamModel(null)
        assertEquals(listOf("Front", "Back"), model.texts.map { it.text })
        assertTrue(model.texts[1].y > model.texts[0].y)
    }
}
