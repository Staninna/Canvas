package com.sameerasw.canvas.fork.projects

import androidx.annotation.Keep
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.sameerasw.canvas.data.TextItem
import com.sameerasw.canvas.model.DrawStroke
import kotlin.math.hypot

/**
 * What a page holds besides its photo, stored as JSON (Gson, same adapters as upstream).
 * Every field has a default so Gson uses the no-arg constructor and older JSON keeps working.
 */
@Keep
data class PageContent(
    val strokes: List<DrawStroke> = emptyList(),
    val texts: List<TextItem> = emptyList(),
    val measurements: List<Measurement> = emptyList()
) {
    /** Gson can leave non-null Kotlin lists null when the JSON says null; never pass that on. */
    @Suppress("USELESS_ELVIS", "SENSELESS_COMPARISON")
    fun sanitized(): PageContent = PageContent(
        strokes = (strokes ?: emptyList()).filter { it != null && it.points != null },
        texts = (texts ?: emptyList()).filter { it != null && it.text != null },
        measurements = (measurements ?: emptyList()).filter { it != null }.map { it.sanitized() }
    )

    val isEmpty: Boolean get() = strokes.isEmpty() && texts.isEmpty() && measurements.isEmpty()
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
    val labelSize: Float = 36f
) {
    val start: Offset get() = Offset(x1, y1)
    val end: Offset get() = Offset(x2, y2)
    val color: Color get() = Color(argb)

    @Suppress("USELESS_ELVIS", "SENSELESS_COMPARISON")
    fun sanitized(): Measurement = copy(
        label = label ?: "",
        value = value ?: "",
        unit = unit ?: MeasureUnit.CM.key
    )

    companion object {
        fun of(
            id: Long,
            start: Offset,
            end: Offset,
            label: String = "",
            value: String = "",
            unit: String = MeasureUnit.CM.key,
            color: Color = Color.Black,
            width: Float = 3f,
            labelSize: Float = 36f
        ) = Measurement(id, start.x, start.y, end.x, end.y, label, value, unit, color.toArgb(), width, labelSize)
    }

    val measureUnit: MeasureUnit get() = MeasureUnit.fromKey(unit)

    /** Length of the line on the page, in world units. */
    val pixelLength: Float get() = hypot(end.x - start.x, end.y - start.y)

    /** "72 cm", or "" when no value was noted. */
    val valueText: String get() = MeasureFormat.value(value, measureUnit)

    /** What the label on the page reads: "Waist · 72 cm", "72 cm", or "Waist". */
    val displayText: String
        get() {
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
            it.measureUnit == unit && it.pixelLength > 1f && (parse(it.value) ?: 0.0) > 0.0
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
        extraStrokes += line(m.start, m.end)
        val len = m.pixelLength
        if (len > 0f) {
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
    return com.sameerasw.canvas.CanvasModel(strokes + extraStrokes, texts + extraTexts, photoUri)
}
