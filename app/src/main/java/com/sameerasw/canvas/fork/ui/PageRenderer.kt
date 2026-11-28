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
import androidx.compose.ui.graphics.drawscope.withTransform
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
import com.sameerasw.canvas.fork.projects.PlacedImage
import com.sameerasw.canvas.fork.projects.ItemRef
import com.sameerasw.canvas.fork.projects.RotatedShape
import com.sameerasw.canvas.model.DrawStroke
import com.sameerasw.canvas.ui.drawing.StrokeDrawer
import com.sameerasw.canvas.ui.drawing.StrokeDrawer.drawPressureSensitiveStroke
import com.sameerasw.canvas.ui.drawing.StrokeDrawer.drawScribbleStroke
import com.sameerasw.canvas.ui.drawing.TextDrawer.drawStringWithFont
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Draws a page (photos, strokes, text, measurements) through a world-to-screen camera. The same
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
        images: List<PlacedImage>,
        bitmaps: Map<String, ImageBitmap>,
        scale: Float,
        offsetX: Float,
        offsetY: Float,
        hiddenStrokes: Set<DrawStroke> = emptySet(),
        hiddenTextIds: Set<Long> = emptySet(),
        hiddenMeasurementIds: Set<Long> = emptySet(),
        draggingTextId: Long? = null,
        textDragDelta: Offset = Offset.Zero,
        shapes: List<RotatedShape> = emptyList(),
        hiddenShapeIds: Set<Long> = emptySet(),
        viewRotation: Float = 0f
    ) {
        fun screen(p: Offset) = Offset(p.x * scale + offsetX, p.y * scale + offsetY)

        // Photos first, in order (last on top); one still loading is simply not drawn yet
        images.forEach { placed ->
            val bmp = bitmaps[placed.file] ?: return@forEach
            val left = floor(placed.x * scale + offsetX)
            val top = floor(placed.y * scale + offsetY)
            val right = ceil(placed.right * scale + offsetX)
            val bottom = ceil(placed.bottom * scale + offsetY)
            drawImage(
                image = bmp,
                srcOffset = IntOffset.Zero,
                srcSize = IntSize(bmp.width, bmp.height),
                dstOffset = IntOffset(left.toInt(), top.toInt()),
                dstSize = IntSize((right - left).toInt().coerceAtLeast(1), (bottom - top).toInt().coerceAtLeast(1)),
                filterQuality = FilterQuality.Medium
            )
        }

        strokes.forEach { stroke ->
            if (stroke in hiddenStrokes) return@forEach
            drawStroke(stroke, scale, ::screen)
        }

        shapes.forEach { sh ->
            if (sh.id in hiddenShapeIds) return@forEach
            drawRotatedShape(sh, screen(sh.center), scale)
        }

        texts.forEach { t ->
            if (t.id in hiddenTextIds) return@forEach
            val delta = if (t.id == draggingTextId) textDragDelta else Offset.Zero
            val pos = screen(Offset(t.x + delta.x, t.y + delta.y))
            drawStringWithFont(context, t.text, pos.x, pos.y, t.size * scale, t.color.toArgb())
        }

        measurements.forEach { m ->
            if (m.id in hiddenMeasurementIds) return@forEach
            drawMeasurement(context, m, screen(m.start), screen(m.end), scale, viewRotation)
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

    /** A turned rectangle or triangle, drawn by upstream's shape drawer inside its rotation. */
    fun DrawScope.drawRotatedShape(sh: RotatedShape, center: Offset, scale: Float) {
        val hw = sh.w * scale / 2f
        val hh = sh.h * scale / 2f
        withTransform({ rotate(sh.angle, center) }) {
            with(StrokeDrawer) {
                drawShape(
                    Offset(center.x - hw, center.y - hh),
                    Offset(center.x + hw, center.y + hh),
                    sh.shapeType,
                    sh.color,
                    sh.width * scale,
                    sh.filled
                )
            }
        }
    }

    /** A soft outline in the opposite tone, so a line stays visible on any photo. */
    private fun haloFor(color: Color): Color =
        if (color.luminance() > 0.5f) Color.Black.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.75f)

    /** Paint for a measurement label at [textSize] pixels. */
    private fun labelPaint(context: Context, textSize: Float, color: Color): Paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = labelTypeface(context)
            this.textSize = textSize
            this.color = (if (color.luminance() > 0.5f) Color.Black else Color.White).toArgb()
        }

    /**
     * Where the label of [m] goes when its line runs from [a] to [b] at [scale] (screen or world
     * units; pass scale 1 and the world points for world units). Null when it has no text.
     */
    fun labelPlacement(
        context: Context,
        m: Measurement,
        a: Offset,
        b: Offset,
        scale: Float,
        viewRotation: Float = 0f
    ): MeasureLabel.Placement? {
        val text = m.displayText
        if (text.isEmpty()) return null
        val textSize = m.labelSize * scale
        if (textSize <= 0f) return null
        val paint = labelPaint(context, textSize, m.color)
        val fm = paint.fontMetrics
        val w = paint.measureText(text) + textSize * 1.1f
        val h = (fm.descent - fm.ascent) + textSize * 0.56f
        val lineWidth = (m.width * scale).coerceAtLeast(1f)
        return MeasureLabel.place(a, b, w, h, lineWidth, MeasureLabel.tickHalf(lineWidth, m.labelSize * scale), viewRotation)
    }

    /**
     * A dimension line: the line, a tick across each end, and the noted value in a pill, turned
     * along the line but never upside down. The pill sits on the middle of the line when the line
     * is long enough, and beside it otherwise, so the line and its ends always stay visible.
     * [a] and [b] are screen positions.
     */
    fun DrawScope.drawMeasurement(
        context: Context,
        m: Measurement,
        a: Offset,
        b: Offset,
        scale: Float,
        viewRotation: Float = 0f
    ) {
        val width = (m.width * scale).coerceAtLeast(1f)
        val halo = haloFor(m.color)
        val haloWidth = width + 2f * max(1.5f, width * 0.35f)
        val dx = b.x - a.x
        val dy = b.y - a.y
        val len = hypot(dx, dy)
        val tickHalf = MeasureLabel.tickHalf(width, m.labelSize * scale)
        val nx = if (len > 0f) -dy / len else 0f
        val ny = if (len > 0f) dx / len else 1f
        val ticks = listOf(a, b).map { p ->
            Offset(p.x + nx * tickHalf, p.y + ny * tickHalf) to Offset(p.x - nx * tickHalf, p.y - ny * tickHalf)
        }

        drawLine(halo, a, b, haloWidth, StrokeCap.Round)
        ticks.forEach { (s, e) -> drawLine(halo, s, e, haloWidth, StrokeCap.Round) }
        drawLine(m.color, a, b, width, StrokeCap.Round)
        ticks.forEach { (s, e) -> drawLine(m.color, s, e, width, StrokeCap.Round) }

        val textSize = m.labelSize * scale
        if (textSize < 3f) return
        val place = labelPlacement(context, m, a, b, scale, viewRotation) ?: return
        val text = m.displayText
        val textPaint = labelPaint(context, textSize, m.color)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = m.color.toArgb() }
        val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = max(1f, textSize * 0.08f)
            color = halo.toArgb()
        }
        val fm = textPaint.fontMetrics
        val textW = textPaint.measureText(text)
        val c = place.center
        val rect = RectF(c.x - place.width / 2f, c.y - place.height / 2f, c.x + place.width / 2f, c.y + place.height / 2f)
        val r = place.height / 2f
        drawIntoCanvas { canvas ->
            val nc = canvas.nativeCanvas
            nc.save()
            nc.rotate(place.angleDeg, c.x, c.y)
            nc.drawRoundRect(rect, r, r, fill)
            nc.drawRoundRect(rect, r, r, outline)
            nc.drawText(text, c.x - textW / 2f, c.y - (fm.ascent + fm.descent) / 2f, textPaint)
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

    /** True when the world point [p] is on the measurement's line or on its label (world units). */
    fun hitsMeasurement(context: Context, m: Measurement, p: Offset, threshold: Float, viewRotation: Float = 0f): Boolean {
        if (distanceToSegment(p, m.start, m.end) <= max(threshold, m.width * 2f)) return true
        val place = labelPlacement(context, m, m.start, m.end, 1f, viewRotation) ?: return false
        return place.contains(p, threshold * 0.5f)
    }

    /** World-space bounds of everything on a page: photos, strokes, text and measurements. */
    fun contentBounds(context: Context, content: PageContent): Rect? {
        var left = Float.POSITIVE_INFINITY
        var top = Float.POSITIVE_INFINITY
        var right = Float.NEGATIVE_INFINITY
        var bottom = Float.NEGATIVE_INFINITY
        fun add(x: Float, y: Float, pad: Float) {
            left = min(left, x - pad); top = min(top, y - pad)
            right = max(right, x + pad); bottom = max(bottom, y + pad)
        }
        content.images.forEach { add(it.x, it.y, 0f); add(it.right, it.bottom, 0f) }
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
            val pad = MeasureLabel.tickHalf(m.width, m.labelSize) + m.width
            add(m.start.x, m.start.y, pad); add(m.end.x, m.end.y, pad)
            labelPlacement(context, m, m.start, m.end, 1f)?.corners()?.forEach { add(it.x, it.y, m.width) }
        }
        content.shapes.forEach { sh -> sh.corners().forEach { add(it.x, it.y, sh.width * 3f) } }
        if (left > right || top > bottom) return null
        return Rect(left, top, right, bottom)
    }

    /** Whether [p] touches stroke [st] closely enough to pick it (page units). */
    fun strokeHit(st: DrawStroke, p: Offset, threshold: Float): Boolean {
        val pts = st.points
        if (pts.isEmpty()) return false
        val t = threshold + st.width / 2f
        if (pts.size >= 2 && st.shapeType == com.sameerasw.canvas.model.ShapeType.CIRCLE) {
            val r = hypot(pts.last().x - pts.first().x, pts.last().y - pts.first().y)
            val d = hypot(p.x - pts.first().x, p.y - pts.first().y)
            return if (st.isFilled) d <= r + t else abs(d - r) <= t
        }
        if (pts.size >= 2 && (st.shapeType == com.sameerasw.canvas.model.ShapeType.RECTANGLE ||
                st.shapeType == com.sameerasw.canvas.model.ShapeType.TRIANGLE)
        ) {
            val a = pts.first()
            val b = pts.last()
            return p.x in (minOf(a.x, b.x) - t)..(maxOf(a.x, b.x) + t) && p.y in (minOf(a.y, b.y) - t)..(maxOf(a.y, b.y) + t)
        }
        if (pts.size >= 2 && (st.isArrow || st.shapeType == com.sameerasw.canvas.model.ShapeType.LINE)) {
            return distanceToSegment(p, pts.first(), pts.last()) <= t
        }
        if (pts.size == 1) return hypot(p.x - pts[0].x, p.y - pts[0].y) <= t
        for (i in 0 until pts.size - 1) if (distanceToSegment(p, pts[i], pts[i + 1]) <= t) return true
        return false
    }

    /** The topmost item at [p] (page units): notes and drawings before photos. */
    fun hitItem(context: Context, content: PageContent, p: Offset, threshold: Float, viewRotation: Float = 0f): ItemRef? {
        content.measurements.asReversed().firstOrNull { hitsMeasurement(context, it, p, threshold, viewRotation) }
            ?.let { return ItemRef.Measure(it.id) }
        content.texts.asReversed().firstOrNull { TextBounds.of(context, it).inflate(threshold).contains(p) }
            ?.let { return ItemRef.Text(it.id) }
        content.shapes.asReversed().firstOrNull { it.hit(p, threshold) }?.let { return ItemRef.Shape(it.id) }
        for (i in content.strokes.indices.reversed()) if (strokeHit(content.strokes[i], p, threshold)) return ItemRef.Stroke(i)
        content.images.asReversed().firstOrNull { it.contains(p) }?.let { return ItemRef.Image(it.id) }
        return null
    }

    /**
     * The selection box of item [ref] as four corners in page units (top-left, top-right,
     * bottom-right, bottom-left of the item's own frame), or null if it is gone.
     */
    fun outlineOf(context: Context, content: PageContent, ref: ItemRef): List<Offset>? {
        fun box(l: Float, t: Float, r: Float, b: Float) = listOf(Offset(l, t), Offset(r, t), Offset(r, b), Offset(l, b))
        return when (ref) {
            is ItemRef.Stroke -> {
                val st = content.strokes.getOrNull(ref.index) ?: return null
                val pts = st.points
                if (pts.isEmpty()) return null
                val pad = st.width / 2f + 4f
                if (pts.size >= 2 && st.shapeType == com.sameerasw.canvas.model.ShapeType.CIRCLE) {
                    val r = hypot(pts.last().x - pts.first().x, pts.last().y - pts.first().y) + pad
                    val c = pts.first()
                    box(c.x - r, c.y - r, c.x + r, c.y + r)
                } else {
                    box(pts.minOf { it.x } - pad, pts.minOf { it.y } - pad, pts.maxOf { it.x } + pad, pts.maxOf { it.y } + pad)
                }
            }
            is ItemRef.Text -> {
                val r = TextBounds.of(context, content.texts.firstOrNull { it.id == ref.id } ?: return null)
                box(r.left, r.top, r.right, r.bottom)
            }
            is ItemRef.Measure -> {
                val m = content.measurements.firstOrNull { it.id == ref.id } ?: return null
                val pad = MeasureLabel.tickHalf(m.width, m.labelSize) + m.width
                box(minOf(m.x1, m.x2) - pad, minOf(m.y1, m.y2) - pad, maxOf(m.x1, m.x2) + pad, maxOf(m.y1, m.y2) + pad)
            }
            is ItemRef.Shape -> {
                val sh = content.shapes.firstOrNull { it.id == ref.id } ?: return null
                val grown = sh.copy(w = sh.w + sh.width + 8f, h = sh.h + sh.width + 8f)
                grown.corners()
            }
            is ItemRef.Image -> {
                val img = content.images.firstOrNull { it.id == ref.id } ?: return null
                box(img.x, img.y, img.right, img.bottom)
            }
        }
    }

    /** World-space bounds of just the photos, or null when there are none. */
    fun imageBounds(images: List<PlacedImage>): Rect? {
        if (images.isEmpty()) return null
        return Rect(images.minOf { it.x }, images.minOf { it.y }, images.maxOf { it.right }, images.maxOf { it.bottom })
    }

    /**
     * Renders a whole page into a bitmap, cropped to its content (photos and drawings) plus a
     * margin, at most [maxSide] pixels on the long side and never enlarged beyond 1:1 for photos.
     * [bitmaps] holds the decoded photos by file name (any resolution). Returns null when empty.
     */
    fun renderPage(
        context: Context,
        content: PageContent,
        bitmaps: Map<String, Bitmap>,
        maxSide: Int,
        background: Color,
        margin: Float = 24f
    ): Bitmap? {
        val bounds = contentBounds(context, content) ?: return null
        val photosOnly = content.images.isNotEmpty() && content.isEmpty
        val pad = if (photosOnly && content.images.size == 1) 0f else margin
        val worldW = (bounds.width + pad * 2f).coerceAtLeast(1f)
        val worldH = (bounds.height + pad * 2f).coerceAtLeast(1f)
        val fit = min(maxSide / worldW, maxSide / worldH)
        val scale = if (content.images.isNotEmpty()) min(fit, 1f) else min(fit, 2f)
        val outW = (worldW * scale).toInt().coerceAtLeast(1)
        val outH = (worldH * scale).toInt().coerceAtLeast(1)
        val image = ImageBitmap(outW, outH)
        val canvas = Canvas(image)
        val offsetX = (-bounds.left + pad) * scale
        val offsetY = (-bounds.top + pad) * scale
        val images = bitmaps.mapValues { it.value.asImageBitmap() }
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, canvas, Size(outW.toFloat(), outH.toFloat())) {
            if (background.alpha > 0f) drawRect(background)
            drawPage(
                context = context,
                strokes = content.strokes,
                texts = content.texts,
                measurements = content.measurements,
                images = content.images,
                bitmaps = images,
                shapes = content.shapes,
                scale = scale,
                offsetX = offsetX,
                offsetY = offsetY
            )
        }
        return image.asAndroidBitmap()
    }
}
