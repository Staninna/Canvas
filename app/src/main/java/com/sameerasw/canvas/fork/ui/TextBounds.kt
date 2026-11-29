package com.sameerasw.canvas.fork.ui

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.core.content.res.ResourcesCompat
import com.sameerasw.canvas.R
import com.sameerasw.canvas.data.TextItem
import com.sameerasw.canvas.fork.projects.TextLook
import kotlin.math.cos
import kotlin.math.sin

/**
 * Where a text item's lines go and the box they fill, for drawing, hit-testing and the
 * selection frame. The text's own frame has its origin at the item's x, y (top-left of the first
 * line, as upstream's TextDrawer placed it) and is turned by [TextLook.angle] around that point.
 */
object TextBounds {
    @Volatile
    private var hand: Typeface? = null
    @Volatile
    private var sans: Typeface? = null
    @Volatile
    private var loaded = false

    /**
     * The typeface for [TextLook.font]: upstream's hand-written font, the app's sans, or the
     * system serif / monospace. Weight and slant are added on the paint, so every font gets them.
     */
    fun typeface(context: Context, font: String): Typeface {
        if (!loaded) {
            hand = try { ResourcesCompat.getFont(context, R.font.font) } catch (_: Exception) { null }
            sans = try { ResourcesCompat.getFont(context, R.font.google_sans_flex) } catch (_: Exception) { null }
            loaded = true
        }
        return when (font) {
            TextLook.FONT_SANS -> sans ?: Typeface.SANS_SERIF
            TextLook.FONT_SERIF -> Typeface.SERIF
            TextLook.FONT_MONO -> Typeface.MONOSPACE
            else -> hand ?: Typeface.DEFAULT
        }
    }

    /** Lines laid out at a text size (page units for geometry, pixels for drawing). */
    class Layout(
        val paint: Paint,
        val lines: List<String>,
        val widths: List<Float>,
        val lineHeight: Float,
        /** Distance from a line's top to its baseline. */
        val baseline: Float,
        val width: Float,
        val height: Float,
        /** Room around the lines that a box background takes. */
        val padX: Float,
        val padY: Float
    ) {
        /** Where line [i] starts, from the frame's left edge. */
        fun lineX(i: Int, align: String): Float = when (align) {
            TextLook.ALIGN_CENTER -> (width - widths[i]) / 2f
            TextLook.ALIGN_END -> width - widths[i]
            else -> 0f
        }
    }

    fun layout(context: Context, text: String, size: Float, look: TextLook): Layout {
        val textSize = if (size <= 0f) 16f else size
        // Linear, unhinted metrics: the text keeps exactly its shape at every zoom instead of
        // snapping to whole pixel sizes (which made it jump while zooming)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.LINEAR_TEXT_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            this.textSize = textSize
            typeface = typeface(context, look.font)
            hinting = Paint.HINTING_OFF
            // Bold and italic are drawn by the paint, so fonts without those faces get them too
            isFakeBoldText = look.bold
            textSkewX = if (look.italic) ITALIC_SKEW else 0f
            isUnderlineText = look.underline
            isStrikeThruText = look.strike
        }
        val fm = paint.fontMetrics
        val lines = text.split('\n')
        // A slanted line leans past its last letter
        val lean = if (look.italic) -ITALIC_SKEW * -fm.ascent else 0f
        val widths = lines.map { if (it.isEmpty()) 0f else paint.measureText(it) + lean }
        val lineHeight = (fm.descent - fm.ascent).coerceAtLeast(textSize)
        val width = (widths.maxOrNull() ?: 0f).coerceAtLeast(textSize * 0.5f)
        val (padX, padY) = when (look.background) {
            TextLook.BG_BOX -> textSize * 0.35f to textSize * 0.18f
            TextLook.BG_OUTLINE -> textSize * 0.1f to textSize * 0.1f
            else -> 0f to 0f
        }
        return Layout(paint, lines, widths, lineHeight, -fm.ascent, width, lineHeight * lines.size, padX, padY)
    }

    private const val ITALIC_SKEW = -0.22f

    /** The text's box in its own (unturned) frame, background included, in page units. */
    fun localBox(context: Context, item: TextItem, look: TextLook): Rect {
        val l = layout(context, item.text, item.size, look)
        return Rect(-l.padX, -l.padY, l.width + l.padX, l.height + l.padY)
    }

    private fun toPage(item: TextItem, look: TextLook, p: Offset): Offset {
        val r = Math.toRadians(look.angle.toDouble())
        val c = cos(r).toFloat()
        val s = sin(r).toFloat()
        return Offset(item.x + p.x * c - p.y * s, item.y + p.x * s + p.y * c)
    }

    private fun toLocal(item: TextItem, look: TextLook, p: Offset): Offset {
        val r = Math.toRadians(look.angle.toDouble())
        val c = cos(r).toFloat()
        val s = sin(r).toFloat()
        val dx = p.x - item.x
        val dy = p.y - item.y
        return Offset(dx * c + dy * s, -dx * s + dy * c)
    }

    /** The box's corners in page units: top-left, top-right, bottom-right, bottom-left. */
    fun corners(context: Context, item: TextItem, look: TextLook): List<Offset> {
        val b = localBox(context, item, look)
        return listOf(Offset(b.left, b.top), Offset(b.right, b.top), Offset(b.right, b.bottom), Offset(b.left, b.bottom))
            .map { toPage(item, look, it) }
    }

    /** Whether page point [p] is on the text (within [slop] page units of its box). */
    fun hit(context: Context, item: TextItem, look: TextLook, p: Offset, slop: Float): Boolean =
        localBox(context, item, look).inflate(slop).contains(toLocal(item, look, p))

    /** The level rectangle around the (possibly turned) text, in page units. */
    fun of(context: Context, item: TextItem, look: TextLook = TextLook()): Rect {
        val c = corners(context, item, look)
        return Rect(c.minOf { it.x }, c.minOf { it.y }, c.maxOf { it.x }, c.maxOf { it.y })
    }
}
