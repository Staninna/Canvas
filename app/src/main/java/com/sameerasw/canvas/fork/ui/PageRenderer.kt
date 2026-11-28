package com.sameerasw.canvas.fork.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.content.res.ResourcesCompat
import com.sameerasw.canvas.R
import com.sameerasw.canvas.data.TextItem
import com.sameerasw.canvas.fork.projects.Measurement
import com.sameerasw.canvas.fork.projects.PageContent
import com.sameerasw.canvas.model.DrawStroke
import com.sameerasw.canvas.ui.drawing.StrokeDrawer
import com.sameerasw.canvas.ui.drawing.StrokeDrawer.drawPressureSensitiveStroke
import com.sameerasw.canvas.ui.drawing.StrokeDrawer.drawScribbleStroke
import com.sameerasw.canvas.ui.drawing.TextDrawer.drawStringWithFont
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Draws a page (photo, strokes, text, measurements) through a world-to-screen camera. The same
 * code draws the live canvas, the thumbnails and the shared image, so they always match.
 * Strokes and text go through upstream's drawers.
 */
object PageRenderer {

    @Volatile
    private var labelTypeface: Typeface? = null

    private fun labelTypeface(context: Context): Typeface =
        labelTypeface ?: run {
            val base = try {
                ResourcesCompat.getFont(context, R.font.google_sans_flex)
            } catch (_: Exception) {
                null
            } ?: Typeface.DEFAULT
            Typeface.create(base, Typeface.BOLD).also { labelTypeface = it }
        }

    fun DrawScope.drawPage(
        context: Context,
        strokes: List<DrawStroke>,
        texts: List<TextItem>,
        measurements: List<Measurement>,
        photo: ImageBitmap?,
        scale: Float,
        offsetX: Float,
        offsetY: Float,
        hiddenStrokes: Set<DrawStroke> = emptySet(),
        hiddenTextIds: Set<Long> = emptySet(),
        hiddenMeasurementIds: Set<Long> = emptySet(),
        draggingTextId: Long? = null,
        textDragDelta: Offset = Offset.Zero,
        photoWorldSize: IntSize? = null
    ) {
        fun screen(p: Offset) = Offset(p.x * scale + offsetX, p.y * scale + offsetY)

        photo?.let { img ->
            val world = photoWorldSize ?: IntSize(img.width, img.height)
            drawImage(
                image = img,
                srcOffset = IntOffset.Zero,
                srcSize = IntSize(img.width, img.height),
                dstOffset = IntOffset(offsetX.toInt(), offsetY.toInt()),
                dstSize = IntSize(
                    ceil(world.width * scale).toInt().coerceAtLeast(1),
                    ceil(world.height * scale).toInt().coerceAtLeast(1)
                ),
                filterQuality = FilterQuality.Medium
            )
        }

        strokes.forEach { stroke ->
            if (stroke in hiddenStrokes) return@forEach
            drawStroke(stroke, scale, ::screen)
        }

        texts.forEach { t ->
            if (t.id in hiddenTextIds) return@forEach
            val delta = if (t.id == draggingTextId) textDragDelta else Offset.Zero
            val pos = screen(Offset(t.x + delta.x, t.y + delta.y))
            drawStringWithFont(context, t.text, pos.x, pos.y, t.size * scale, t.color.toArgb())
        }

        measurements.forEach { m ->
            if (m.id in hiddenMeasurementIds) return@forEach
            drawMeasurement(context, m, screen(m.start), screen(m.end), scale)
        }
    }

    fun DrawScope.drawStroke(stroke: DrawStroke, scale: Float, screen: (Offset) -> Offset) {
        val screenPoints = stroke.points.map(screen)
        when {
            stroke.isArrow && screenPoints.size >= 2 -> with(StrokeDrawer) {
                drawArrow(screenPoints.first(), screenPoints.last(), stroke.color, stroke.width * scale)
            }

            stroke.shapeType != null && screenPoints.size >= 2 -> with(StrokeDrawer) {
                drawShape(
                    screenPoints.first(),
                    screenPoints.last(),
                    stroke.shapeType,
                    stroke.color,
                    stroke.width * scale,
                    stroke.isFilled
                )
            }

            stroke.isFromStylus && stroke.stylusPoints != null && stroke.stylusPoints.size >= 2 ->
                drawPressureSensitiveStroke(
                    stroke.stylusPoints.map { it.copy(offset = screen(it.offset)) },
                    stroke.color,
                    stroke.width * scale,
                    stroke.style
                )

            screenPoints.size >= 2 -> drawScribbleStroke(screenPoints, stroke.color, stroke.width * scale, stroke.style)
        }
    }

    /** A soft outline in the opposite tone, so a line stays visible on any photo. */
    private fun haloFor(color: Color): Color =
        if (color.luminance() > 0.5f) Color.Black.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.75f)

    /**
     * A dimension line: the line, a tick across each end, and the noted value in a pill in the
     * middle, turned along the line but never upside down. [a] and [b] are screen positions.
     */
    fun DrawScope.drawMeasurement(context: Context, m: Measurement, a: Offset, b: Offset, scale: Float) {
        val width = (m.width * scale).coerceAtLeast(1f)
        val halo = haloFor(m.color)
        val haloWidth = width + 2f * max(1.5f, width * 0.35f)
        val dx = b.x - a.x
        val dy = b.y - a.y
        val len = hypot(dx, dy)
        val tickHalf = max(width * 3f, m.labelSize * scale * 0.35f)
        val nx = if (len > 0f) -dy / len else 0f
        val ny = if (len > 0f) dx / len else 1f
        val ticks = listOf(a, b).map { p ->
            Offset(p.x + nx * tickHalf, p.y + ny * tickHalf) to Offset(p.x - nx * tickHalf, p.y - ny * tickHalf)
        }

        drawLine(halo, a, b, haloWidth, StrokeCap.Round)
        ticks.forEach { (s, e) -> drawLine(halo, s, e, haloWidth, StrokeCap.Round) }
        drawLine(m.color, a, b, width, StrokeCap.Round)
        ticks.forEach { (s, e) -> drawLine(m.color, s, e, width, StrokeCap.Round) }

        val text = m.displayText
        if (text.isEmpty()) return
        val textSize = m.labelSize * scale
        if (textSize < 3f) return
        val mid = Offset((a.x + b.x) / 2f, (a.y + b.y) / 2f)
        var angle = Math.toDegrees(atan2(dy, dx).toDouble()).toFloat()
        if (angle > 90f) angle -= 180f
        if (angle < -90f) angle += 180f

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = labelTypeface(context)
            this.textSize = textSize
            color = (if (m.color.luminance() > 0.5f) Color.Black else Color.White).toArgb()
        }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = m.color.toArgb() }
        val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = max(1f, textSize * 0.08f)
            color = halo.toArgb()
        }
        val fm = textPaint.fontMetrics
        val textW = textPaint.measureText(text)
        val padX = textSize * 0.55f
        val padY = textSize * 0.28f
        val h = (fm.descent - fm.ascent) + padY * 2f
        val w = textW + padX * 2f
        val rect = RectF(mid.x - w / 2f, mid.y - h / 2f, mid.x + w / 2f, mid.y + h / 2f)
        drawIntoCanvas { canvas ->
            val nc = canvas.nativeCanvas
            nc.save()
            nc.rotate(angle, mid.x, mid.y)
            nc.drawRoundRect(rect, h / 2f, h / 2f, fill)
            nc.drawRoundRect(rect, h / 2f, h / 2f, outline)
            nc.drawText(text, mid.x - textW / 2f, mid.y - (fm.ascent + fm.descent) / 2f, textPaint)
            nc.restore()
        }
    }

    /** Distance from [p] to the segment [a]-[b]. */
    fun distanceToSegment(p: Offset, a: Offset, b: Offset): Float {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val lenSq = dx * dx + dy * dy
        val t = if (lenSq == 0f) 0f else (((p.x - a.x) * dx + (p.y - a.y) * dy) / lenSq).coerceIn(0f, 1f)
        return hypot(p.x - (a.x + t * dx), p.y - (a.y + t * dy))
    }

    /** True when the world point [p] is on the measurement's line or its label (world units). */
    fun hitsMeasurement(m: Measurement, p: Offset, threshold: Float): Boolean {
        val reach = max(threshold, m.labelSize * 0.7f)
        return distanceToSegment(p, m.start, m.end) <= reach
    }

    /** World-space bounds of everything on a page, including a photo of [photoSize] at the origin. */
    fun contentBounds(context: Context, content: PageContent, photoSize: IntSize?): Rect? {
        var left = Float.POSITIVE_INFINITY
        var top = Float.POSITIVE_INFINITY
        var right = Float.NEGATIVE_INFINITY
        var bottom = Float.NEGATIVE_INFINITY
        fun add(x: Float, y: Float, pad: Float) {
            left = min(left, x - pad); top = min(top, y - pad)
            right = max(right, x + pad); bottom = max(bottom, y + pad)
        }
        photoSize?.let { add(0f, 0f, 0f); add(it.width.toFloat(), it.height.toFloat(), 0f) }
        content.strokes.forEach { s ->
            val pad = s.width * 3f
            if (s.shapeType == com.sameerasw.canvas.model.ShapeType.CIRCLE && s.points.size >= 2) {
                val c = s.points.first()
                val r = hypot(s.points.last().x - c.x, s.points.last().y - c.y)
                add(c.x, c.y, r + pad)
            } else {
                s.points.forEach { add(it.x, it.y, pad) }
            }
        }
        content.texts.forEach { t ->
            val r = TextBounds.of(context, t)
            add(r.left, r.top, 0f); add(r.right, r.bottom, 0f)
        }
        content.measurements.forEach { m ->
            val pad = m.labelSize * 2f
            add(m.start.x, m.start.y, pad); add(m.end.x, m.end.y, pad)
        }
        if (left > right || top > bottom) return null
        return Rect(left, top, right, bottom)
    }

    /**
     * Renders a whole page into a bitmap, cropped to its content (or its photo) plus a margin,
     * at most [maxSide] pixels on the long side and never enlarged beyond 1:1 for photos.
     * Returns null for an empty page.
     */
    fun renderPage(
        context: Context,
        content: PageContent,
        photo: Bitmap?,
        photoWorldSize: IntSize?,
        maxSide: Int,
        background: Color,
        margin: Float = 24f
    ): Bitmap? {
        val bounds = contentBounds(context, content, photoWorldSize) ?: return null
        val pad = if (photoWorldSize != null && content.isEmpty) 0f else margin
        val worldW = (bounds.width + pad * 2f).coerceAtLeast(1f)
        val worldH = (bounds.height + pad * 2f).coerceAtLeast(1f)
        val fit = min(maxSide / worldW, maxSide / worldH)
        val scale = if (photoWorldSize != null) min(fit, 1f) else min(fit, 2f)
        val outW = (worldW * scale).toInt().coerceAtLeast(1)
        val outH = (worldH * scale).toInt().coerceAtLeast(1)
        val image = ImageBitmap(outW, outH)
        val canvas = Canvas(image)
        val offsetX = (-bounds.left + pad) * scale
        val offsetY = (-bounds.top + pad) * scale
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, canvas, Size(outW.toFloat(), outH.toFloat())) {
            if (background.alpha > 0f) drawRect(background)
            drawPage(
                context = context,
                strokes = content.strokes,
                texts = content.texts,
                measurements = content.measurements,
                photo = photo?.asImageBitmap(),
                scale = scale,
                offsetX = offsetX,
                offsetY = offsetY,
                photoWorldSize = photoWorldSize
            )
        }
        return image.asAndroidBitmap()
    }
}
