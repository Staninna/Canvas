package com.sameerasw.canvas.fork.projects

import androidx.annotation.Keep
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.sameerasw.canvas.data.TextItem
import com.sameerasw.canvas.model.DrawStroke
import com.sameerasw.canvas.model.PenStyle
import com.sameerasw.canvas.model.ShapeType
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * What a page holds: its photos, strokes, text and measurements, stored as JSON (Gson, same
 * adapters as upstream). Every field has a default so Gson uses the no-arg constructor and older
 * JSON keeps working (pages from before multiple photos keep their one photo in the page row;
 * ProjectRepository.loadContent turns it into the first image).
 */
@Keep
data class PageContent(
    val strokes: List<DrawStroke> = emptyList(),
    val texts: List<TextItem> = emptyList(),
    val measurements: List<Measurement> = emptyList(),
    val images: List<PlacedImage> = emptyList(),
    val shapes: List<RotatedShape> = emptyList(),
    /** Drawing layers, bottom first. Empty means one default layer (pages from before layers). */
    val layers: List<Layer> = emptyList(),
    /** The layer of each stroke, in the same order as [strokes] (strokes are upstream's class). */
    val strokeLayers: List<Long> = emptyList(),
    /** The layer of each text, by text id (text items are upstream's class). */
    val textLayers: Map<String, Long> = emptyMap(),
    val photosHidden: Boolean = false,
    val photosLocked: Boolean = false,
    /** How each text looks (turn, bold, background), by text id; plain texts have no entry. */
    val textLooks: Map<String, TextLook> = emptyMap()
) {
    /** Gson can leave non-null Kotlin lists null when the JSON says null; never pass that on. */
    @Suppress("USELESS_ELVIS", "SENSELESS_COMPARISON")
    fun sanitized(): PageContent {
        val layerList = (layers ?: emptyList()).filter { it != null }.map { it.copy(name = it.name ?: "") }
            .distinctBy { it.id }.ifEmpty { listOf(Layer.DEFAULT) }
        val known = layerList.map { it.id }.toSet()
        val bottom = layerList.first().id
        fun fix(id: Long?) = if (id != null && id in known) id else bottom
        val rawStrokes = strokes ?: emptyList()
        val rawLayers = strokeLayers ?: emptyList()
        // Keep each stroke's layer next to it while dropping unreadable strokes
        val kept = rawStrokes.mapIndexedNotNull { i, st ->
            if (st == null || st.points == null || (st.points as List<Any?>).any { p -> p == null }) null
            else {
                // Rebuilt rather than copied: Gson can leave non-null fields (style) null, and
                // copy() would throw on them
                val stylus = st.stylusPoints as List<Any?>?
                DrawStroke(
                    points = st.points,
                    color = st.color,
                    width = st.width,
                    style = (st.style as PenStyle?) ?: PenStyle.NORMAL,
                    isArrow = st.isArrow,
                    shapeType = st.shapeType,
                    isFilled = st.isFilled,
                    stylusPoints = if (stylus != null && stylus.any { it == null }) null else st.stylusPoints,
                    isFromStylus = st.isFromStylus
                ) to fix(rawLayers.getOrNull(i))
            }
        }
        val textList = (texts ?: emptyList()).filter { it != null && it.text != null }
        val rawTextLayers = textLayers ?: emptyMap()
        val rawLooks = (textLooks ?: emptyMap()).filter { (k, v) -> k != null && v != null }
        return PageContent(
            strokes = kept.map { it.first },
            texts = textList,
            measurements = (measurements ?: emptyList()).filter { it != null }.map { it.sanitized().let { m -> m.copy(layer = fix(m.layer)) } },
            images = (images ?: emptyList()).filter { it != null && !it.file.isNullOrEmpty() && it.w > 0f && it.h > 0f },
            shapes = (shapes ?: emptyList()).filter { it != null && it.w > 0f && it.h > 0f && it.angle.isFinite() }
                .map { it.copy(type = it.type ?: ShapeType.RECTANGLE.name, layer = fix(it.layer)) },
            layers = layerList,
            strokeLayers = kept.map { it.second },
            textLayers = textList.associate { it.id.toString() to fix(rawTextLayers[it.id.toString()]) },
            photosHidden = photosHidden,
            photosLocked = photosLocked,
            textLooks = textList.mapNotNull { t ->
                rawLooks[t.id.toString()]?.sanitized()?.takeIf { !it.isPlain }?.let { t.id.toString() to it }
            }.toMap()
        )
    }

    /** No drawing, text or measurements (photos not counted). */
    val isEmpty: Boolean get() = strokes.isEmpty() && texts.isEmpty() && measurements.isEmpty() && shapes.isEmpty()

    /** File name of the first photo, kept in the page row for covers and older code. */
    val coverPhoto: String? get() = images.firstOrNull()?.file
}

/**
 * A rectangle or triangle drawn while the canvas was turned: upstream's shapes are always level
 * with the page, so a turned one is kept here as its center, size and angle (degrees, clockwise),
 * and drawn with upstream's shape drawer inside that rotation.
 */
@Keep
data class RotatedShape(
    val id: Long = 0L,
    val type: String = ShapeType.RECTANGLE.name,
    val cx: Float = 0f,
    val cy: Float = 0f,
    val w: Float = 0f,
    val h: Float = 0f,
    val angle: Float = 0f,
    val argb: Int = 0xFF000000.toInt(),
    val width: Float = 4f,
    val filled: Boolean = false,
    val layer: Long = 0L
) {
    val shapeType: ShapeType get() = ShapeType.entries.firstOrNull { it.name == type } ?: ShapeType.RECTANGLE
    val center: Offset get() = Offset(cx, cy)
    val color: Color get() = Color(argb)

    /** [p] in the shape's own unturned frame, relative to its center. */
    fun toLocal(p: Offset): Offset {
        val r = Math.toRadians(-angle.toDouble())
        val c = cos(r).toFloat()
        val s = sin(r).toFloat()
        val dx = p.x - cx
        val dy = p.y - cy
        return Offset(dx * c - dy * s, dx * s + dy * c)
    }

    /** The four corners of its box, in page coordinates. */
    fun corners(): List<Offset> {
        val r = Math.toRadians(angle.toDouble())
        val c = cos(r).toFloat()
        val s = sin(r).toFloat()
        return listOf(-w / 2 to -h / 2, w / 2 to -h / 2, w / 2 to h / 2, -w / 2 to h / 2).map { (x, y) ->
            Offset(cx + x * c - y * s, cy + x * s + y * c)
        }
    }

    /** Near or on the shape's box (like upstream's hit test for shapes), within [threshold]. */
    fun hit(p: Offset, threshold: Float): Boolean {
        val l = toLocal(p)
        return abs(l.x) <= w / 2 + threshold && abs(l.y) <= h / 2 + threshold
    }

    /** The outline as corner points (closed: last joins first). */
    fun outline(): List<Offset> {
        val k = corners()
        return if (shapeType == ShapeType.TRIANGLE) {
            // As upstream draws it: bottom-left, top-middle, bottom-right of the box
            listOf(k[3], Offset((k[0].x + k[1].x) / 2f, (k[0].y + k[1].y) / 2f), k[2])
        } else k
    }
}

/**
 * A photo placed on a page: its file in PhotoStore and the world rectangle it fills. The first
 * photo of a page sits at the origin at its pixel size; more photos are placed beside it.
 */
@Keep
data class PlacedImage(
    val id: Long = 0L,
    val file: String = "",
    val x: Float = 0f,
    val y: Float = 0f,
    val w: Float = 0f,
    val h: Float = 0f
) {
    val right: Float get() = x + w
    val bottom: Float get() = y + h

    fun contains(p: Offset, slop: Float = 0f): Boolean =
        p.x >= x - slop && p.x <= right + slop && p.y >= y - slop && p.y <= bottom + slop
}

/** Which strokes (by index), texts and measurements sit entirely on a photo. */
data class Attached(
    val strokes: Set<Int>,
    val texts: Set<Long>,
    val measurements: Set<Long>,
    val shapes: Set<Long> = emptySet()
) {
    val isEmpty: Boolean get() = strokes.isEmpty() && texts.isEmpty() && measurements.isEmpty() && shapes.isEmpty()
}

/** Everything drawn entirely on [img]: it moves and scales with the photo. */
fun PageContent.attachedTo(img: PlacedImage): Attached = Attached(
    strokes = strokes.indices.filter { i ->
        val pts = strokes[i].points
        pts.isNotEmpty() && pts.all { img.contains(it) }
    }.toSet(),
    texts = texts.filter { img.contains(Offset(it.x, it.y)) }.map { it.id }.toSet(),
    measurements = measurements.filter { img.contains(it.start) && img.contains(it.end) }.map { it.id }.toSet(),
    shapes = shapes.filter { sh -> sh.corners().all { img.contains(it) } }.map { it.id }.toSet()
)

/**
 * Moves and scales the [attached] items the way [from] became [to] (same aspect ratio), so
 * drawings stay on the spot of the photo they were made on.
 */
fun PageContent.moveAttached(attached: Attached, from: PlacedImage, to: PlacedImage): PageContent {
    if (attached.isEmpty || from.w <= 0f) return this
    val s = to.w / from.w
    fun map(p: Offset) = Offset(to.x + (p.x - from.x) * s, to.y + (p.y - from.y) * s)
    return copy(
        strokes = strokes.mapIndexed { i, st ->
            if (i !in attached.strokes) st else st.copy(
                points = st.points.map(::map),
                width = st.width * s,
                stylusPoints = st.stylusPoints?.map { it.copy(offset = map(it.offset)) }
            )
        },
        texts = texts.map { t ->
            if (t.id !in attached.texts) t else {
                val p = map(Offset(t.x, t.y))
                t.copy(x = p.x, y = p.y, size = t.size * s)
            }
        },
        measurements = measurements.map { m ->
            if (m.id !in attached.measurements) m else {
                val a = map(m.start)
                val b = map(m.end)
                m.copy(x1 = a.x, y1 = a.y, x2 = b.x, y2 = b.y, width = m.width * s, labelSize = m.labelSize * s)
            }
        },
        shapes = shapes.map { sh ->
            if (sh.id !in attached.shapes) sh else {
                val c = map(sh.center)
                sh.copy(cx = c.x, cy = c.y, w = sh.w * s, h = sh.h * s, width = sh.width * s)
            }
        }
    )
}

/**
 * Where a new photo of [pixelW] x [pixelH] goes: at the origin at its pixel size on an empty
 * page, otherwise to the right of everything already there, scaled to the first photo's height.
 */
fun PageContent.placeNewImage(id: Long, file: String, pixelW: Int, pixelH: Int, contentRight: Float?, contentTop: Float?): PlacedImage {
    val first = images.firstOrNull()
    if (first == null && contentRight == null) return PlacedImage(id, file, 0f, 0f, pixelW.toFloat(), pixelH.toFloat())
    val h = first?.h ?: pixelH.toFloat()
    val w = h * pixelW / pixelH.coerceAtLeast(1)
    val gap = h * 0.04f
    val x = (contentRight ?: images.maxOf { it.right }) + gap
    val y = first?.y ?: (contentTop ?: 0f)
    return PlacedImage(id, file, x, y, w, h)
}

/** Units a measurement can be noted in. [key] is what is stored. */
enum class MeasureUnit(val key: String, val symbol: String) {
    CM("cm", "cm"),
    MM("mm", "mm"),
    INCH("in", "in");

    companion object {
        fun fromKey(key: String?): MeasureUnit = entries.firstOrNull { it.key == key } ?: CM
    }
}

/**
 * A dimension line drawn over a page: two end points in world coordinates, plus what the
 * user noted for it ("Waist", "72", cm). [width] and [labelSize] are world units, chosen when
 * it was drawn so it looks the same at the zoom it was placed at.
 *
 * Stored with plain numbers (not Compose's packed Offset/Color) so saved pages never depend
 * on how a library packs its values.
 */
@Keep
data class Measurement(
    val id: Long = 0L,
    val x1: Float = 0f,
    val y1: Float = 0f,
    val x2: Float = 0f,
    val y2: Float = 0f,
    val label: String = "",
    val value: String = "",
    val unit: String = MeasureUnit.CM.key,
    val argb: Int = 0xFF000000.toInt(),
    val width: Float = 3f,
    val labelSize: Float = 36f,
    /** [KIND_MEASURE] (a dimension with a value) or [KIND_LINE] (a plain line, label optional). */
    val kind: String = KIND_MEASURE,
    /** For a line: an arrowhead at its end. */
    val arrow: Boolean = false,
    val layer: Long = 0L
) {
    val isLine: Boolean get() = kind == KIND_LINE
    val start: Offset get() = Offset(x1, y1)
    val end: Offset get() = Offset(x2, y2)
    val color: Color get() = Color(argb)

    @Suppress("USELESS_ELVIS", "SENSELESS_COMPARISON")
    fun sanitized(): Measurement = copy(
        label = label ?: "",
        value = value ?: "",
        unit = unit ?: MeasureUnit.CM.key,
        kind = if (kind == KIND_LINE) KIND_LINE else KIND_MEASURE
    )

    companion object {
        const val KIND_MEASURE = "measure"
        const val KIND_LINE = "line"

        fun of(
            id: Long,
            start: Offset,
            end: Offset,
            label: String = "",
            value: String = "",
            unit: String = MeasureUnit.CM.key,
            color: Color = Color.Black,
            width: Float = 3f,
            labelSize: Float = 36f,
            kind: String = KIND_MEASURE,
            arrow: Boolean = false
        ) = Measurement(id, start.x, start.y, end.x, end.y, label, value, unit, color.toArgb(), width, labelSize, kind, arrow)
    }

    val measureUnit: MeasureUnit get() = MeasureUnit.fromKey(unit)

    /** Length of the line on the page, in world units. */
    val pixelLength: Float get() = hypot(end.x - start.x, end.y - start.y)

    /** "72 cm", or "" when no value was noted. */
    val valueText: String get() = MeasureFormat.value(value, measureUnit)

    /** What the label on the page reads: "Waist · 72 cm", "72 cm", or "Waist". */
    val displayText: String
        get() {
            if (isLine) return label.trim()
            val v = valueText
            val l = label.trim()
            return when {
                l.isNotEmpty() && v.isNotEmpty() -> "$l · $v"
                v.isNotEmpty() -> v
                else -> l
            }
        }
}

/** Parsing and formatting of noted values. Pure functions, unit tested. */
object MeasureFormat {
    /** Formats a value as noted with its unit, trimming stray spaces: "72.5 cm". */
    fun value(raw: String, unit: MeasureUnit): String {
        val v = raw.trim().replace(Regex("\\s+"), " ")
        return if (v.isEmpty()) "" else "$v ${unit.symbol}"
    }

    /**
     * Reads a noted value as a number: "72", "72.5", "72,5", "28 1/2", "1/2". Null when it is
     * not a number (e.g. "approx. a hand").
     */
    fun parse(raw: String): Double? {
        val s = raw.trim().replace(',', '.')
        if (s.isEmpty()) return null
        s.toDoubleOrNull()?.let { return it }
        val mixed = Regex("^(\\d+(?:\\.\\d+)?)\\s+(\\d+)\\s*/\\s*(\\d+)$").matchEntire(s)
        if (mixed != null) {
            val (whole, num, den) = mixed.destructured
            val d = den.toDouble()
            if (d == 0.0) return null
            return whole.toDouble() + num.toDouble() / d
        }
        val frac = Regex("^(\\d+)\\s*/\\s*(\\d+)$").matchEntire(s)
        if (frac != null) {
            val (num, den) = frac.destructured
            val d = den.toDouble()
            if (d == 0.0) return null
            return num.toDouble() / d
        }
        return null
    }

    /** A number as a short editable value: 45.0 -> "45", 45.25 -> "45.3". */
    fun number(value: Double): String {
        val rounded = Math.round(value * 10.0) / 10.0
        return if (rounded == Math.floor(rounded)) rounded.toLong().toString() else rounded.toString()
    }

    /**
     * Estimates the value of a new line of [pixelLength] from the most recent measurement on the
     * page that has a number in the same unit (same photo, so the same scale, roughly).
     */
    fun estimate(pixelLength: Float, unit: MeasureUnit, existing: List<Measurement>): Double? {
        if (pixelLength <= 0f) return null
        val ref = existing.lastOrNull {
            !it.isLine && it.measureUnit == unit && it.pixelLength > 1f && (parse(it.value) ?: 0.0) > 0.0
        } ?: return null
        val perPixel = parse(ref.value)!! / ref.pixelLength
        return pixelLength * perPixel
    }
}

/**
 * The page in upstream's `.canvas` format, which has no measurements: each one becomes a line,
 * two end ticks and a text label, so the file still shows them when opened elsewhere.
 */
fun PageContent.toUpstreamModel(photoUri: String?): com.sameerasw.canvas.CanvasModel {
    val extraStrokes = mutableListOf<DrawStroke>()
    val extraTexts = mutableListOf<TextItem>()
    measurements.forEachIndexed { index, m ->
        fun line(a: Offset, b: Offset) = DrawStroke(
            points = listOf(a, b),
            color = m.color,
            width = m.width,
            shapeType = com.sameerasw.canvas.model.ShapeType.LINE
        )
        if (m.isLine && m.arrow) {
            extraStrokes += DrawStroke(points = listOf(m.start, m.end), color = m.color, width = m.width, isArrow = true)
        } else {
            extraStrokes += line(m.start, m.end)
        }
        val len = m.pixelLength
        if (len > 0f && !m.isLine) {
            val half = maxOf(m.width * 3f, m.labelSize * 0.35f)
            val nx = -(m.end.y - m.start.y) / len * half
            val ny = (m.end.x - m.start.x) / len * half
            listOf(m.start, m.end).forEach { p ->
                extraStrokes += line(Offset(p.x + nx, p.y + ny), Offset(p.x - nx, p.y - ny))
            }
        }
        val text = m.displayText
        if (text.isNotEmpty()) {
            val midX = (m.start.x + m.end.x) / 2f
            val midY = (m.start.y + m.end.y) / 2f
            extraTexts += TextItem(
                id = m.id + index + 1,
                x = midX - text.length * m.labelSize * 0.27f,
                y = midY - m.labelSize * 1.5f,
                text = text,
                size = m.labelSize,
                color = m.color
            )
        }
    }
    shapes.forEach { sh ->
        val pts = sh.outline()
        pts.indices.forEach { i ->
            extraStrokes += DrawStroke(
                points = listOf(pts[i], pts[(i + 1) % pts.size]),
                color = sh.color,
                width = sh.width,
                shapeType = com.sameerasw.canvas.model.ShapeType.LINE
            )
        }
    }
    // Upstream draws text on one line and level: a text of several lines becomes one item per line
    // (its turn, weight and background are lost)
    val flatTexts = texts.flatMap { t ->
        val lines = t.text.split('\n')
        if (lines.size <= 1) listOf(t)
        else lines.mapIndexedNotNull { i, line ->
            if (line.isBlank()) null
            else t.copy(id = if (i == 0) t.id else t.id * 31 + i, y = t.y + i * t.size * 1.2f, text = line)
        }
    }
    return com.sameerasw.canvas.CanvasModel(strokes + extraStrokes, flatTexts + extraTexts, photoUri)
}
