package com.sameerasw.canvas.fork.projects

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.sameerasw.canvas.model.ShapeType
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** One thing on a page that can be selected and edited. */
sealed interface ItemRef {
    /** A stroke (pen, arrow, line, level shape) by its position in [PageContent.strokes]. */
    data class Stroke(val index: Int) : ItemRef
    data class Text(val id: Long) : ItemRef
    data class Measure(val id: Long) : ItemRef
    data class Shape(val id: Long) : ItemRef
    data class Image(val id: Long) : ItemRef

    /** Whether it can be turned (photos stay level). */
    val canRotate: Boolean get() = this !is Image

    /** Whether it has a colour of its own. */
    val canRecolor: Boolean get() = this !is Image
}

/**
 * Move by [translate], scale by [scale] and turn by [rotate] degrees (clockwise), both around
 * [pivot] (page coordinates).
 */
data class Similarity(val pivot: Offset, val translate: Offset = Offset.Zero, val scale: Float = 1f, val rotate: Float = 0f) {
    private val c = cos(Math.toRadians(rotate.toDouble())).toFloat()
    private val s = sin(Math.toRadians(rotate.toDouble())).toFloat()

    fun map(p: Offset): Offset {
        val dx = (p.x - pivot.x) * scale
        val dy = (p.y - pivot.y) * scale
        return Offset(pivot.x + dx * c - dy * s + translate.x, pivot.y + dx * s + dy * c + translate.y)
    }

    val isTurned: Boolean get() = abs(((rotate % 360f) + 360f) % 360f) > 0.01f
}

/** True when [ref] points at something that exists in this page. */
fun PageContent.has(ref: ItemRef): Boolean = when (ref) {
    is ItemRef.Stroke -> ref.index in strokes.indices
    is ItemRef.Text -> texts.any { it.id == ref.id }
    is ItemRef.Measure -> measurements.any { it.id == ref.id }
    is ItemRef.Shape -> shapes.any { it.id == ref.id }
    is ItemRef.Image -> images.any { it.id == ref.id }
}

/**
 * The page with item [ref] moved, scaled and turned by [t]. A level rectangle or triangle that
 * gets turned becomes a [RotatedShape] with id [newShapeId]. Returns the page and the item's
 * reference afterwards. Photos are handled by the editor (drawings on them follow).
 */
fun PageContent.transformItem(ref: ItemRef, t: Similarity, newShapeId: Long): Pair<PageContent, ItemRef> {
    val s = t.scale
    return when (ref) {
        is ItemRef.Stroke -> {
            val st = strokes.getOrNull(ref.index) ?: return this to ref
            val type = st.shapeType
            if (t.isTurned && (type == ShapeType.RECTANGLE || type == ShapeType.TRIANGLE) && st.points.size >= 2) {
                val a = st.points.first()
                val b = st.points.last()
                val center = Offset((a.x + b.x) / 2f, (a.y + b.y) / 2f)
                // Upstream points a triangle toward where the drag started
                val flip = if (type == ShapeType.TRIANGLE && b.y < a.y) 180f else 0f
                val m = t.map(center)
                val shape = RotatedShape(
                    id = newShapeId,
                    type = type.name,
                    cx = m.x,
                    cy = m.y,
                    w = abs(b.x - a.x) * s,
                    h = abs(b.y - a.y) * s,
                    angle = t.rotate + flip,
                    argb = st.color.toArgb(),
                    width = st.width * s,
                    filled = st.isFilled,
                    layer = strokeLayer(ref.index)
                )
                if (shape.w <= 0f || shape.h <= 0f) return this to ref
                minusStrokes(setOf(ref.index)).copy(shapes = shapes + shape) to ItemRef.Shape(newShapeId)
            } else {
                val moved = st.copy(
                    points = st.points.map(t::map),
                    width = st.width * s,
                    stylusPoints = st.stylusPoints?.map { it.copy(offset = t.map(it.offset)) }
                )
                copy(strokes = strokes.mapIndexed { i, x -> if (i == ref.index) moved else x }) to ref
            }
        }

        is ItemRef.Text -> {
            val tx = texts.firstOrNull { it.id == ref.id } ?: return this to ref
            // The text turns around its top-left corner, so moving that corner and adding the
            // turn moves the whole box exactly as the similarity says
            val p = t.map(Offset(tx.x, tx.y))
            val moved = copy(texts = texts.map { if (it.id == ref.id) it.copy(x = p.x, y = p.y, size = it.size * s) else it })
            val look = textLook(ref.id)
            (if (t.isTurned) moved.withTextLook(ref.id, look.copy(angle = look.angle + t.rotate)) else moved) to ref
        }

        is ItemRef.Measure -> copy(measurements = measurements.map { m ->
            if (m.id != ref.id) m else {
                val a = t.map(m.start)
                val b = t.map(m.end)
                m.copy(x1 = a.x, y1 = a.y, x2 = b.x, y2 = b.y, width = m.width * s, labelSize = m.labelSize * s)
            }
        }) to ref

        is ItemRef.Shape -> copy(shapes = shapes.map { sh ->
            if (sh.id != ref.id) sh else {
                val c = t.map(sh.center)
                sh.copy(cx = c.x, cy = c.y, w = sh.w * s, h = sh.h * s, angle = sh.angle + t.rotate, width = sh.width * s)
            }
        }) to ref

        is ItemRef.Image -> this to ref
    }
}

/** The page without item [ref]. */
fun PageContent.removeItem(ref: ItemRef): PageContent = when (ref) {
    is ItemRef.Stroke -> minusStrokes(setOf(ref.index))
    is ItemRef.Text -> copy(
        texts = texts.filterNot { it.id == ref.id },
        textLayers = textLayers - ref.id.toString(),
        textLooks = textLooks - ref.id.toString()
    )
    is ItemRef.Measure -> copy(measurements = measurements.filterNot { it.id == ref.id })
    is ItemRef.Shape -> copy(shapes = shapes.filterNot { it.id == ref.id })
    is ItemRef.Image -> copy(images = images.filterNot { it.id == ref.id })
}

/** The page with a copy of [ref] moved by [offset]; returns the copy's reference. */
fun PageContent.duplicateItem(ref: ItemRef, offset: Offset, newId: Long): Pair<PageContent, ItemRef> {
    val t = Similarity(Offset.Zero, translate = offset)
    return when (ref) {
        is ItemRef.Stroke -> {
            val st = strokes.getOrNull(ref.index) ?: return this to ref
            val copy = st.copy(points = st.points.map(t::map), stylusPoints = st.stylusPoints?.map { it.copy(offset = t.map(it.offset)) })
            plusStroke(copy, strokeLayer(ref.index)) to ItemRef.Stroke(strokes.size)
        }
        is ItemRef.Text -> {
            val tx = texts.firstOrNull { it.id == ref.id } ?: return this to ref
            plusText(tx.copy(id = newId, x = tx.x + offset.x, y = tx.y + offset.y), textLayer(tx.id), textLook(tx.id)) to ItemRef.Text(newId)
        }
        is ItemRef.Measure -> {
            val m = measurements.firstOrNull { it.id == ref.id } ?: return this to ref
            copy(measurements = measurements + m.copy(id = newId, x1 = m.x1 + offset.x, y1 = m.y1 + offset.y, x2 = m.x2 + offset.x, y2 = m.y2 + offset.y)) to ItemRef.Measure(newId)
        }
        is ItemRef.Shape -> {
            val sh = shapes.firstOrNull { it.id == ref.id } ?: return this to ref
            copy(shapes = shapes + sh.copy(id = newId, cx = sh.cx + offset.x, cy = sh.cy + offset.y)) to ItemRef.Shape(newId)
        }
        is ItemRef.Image -> this to ref
    }
}

/** The page with item [ref] in [color]. */
fun PageContent.recolorItem(ref: ItemRef, color: Color): PageContent = when (ref) {
    is ItemRef.Stroke -> copy(strokes = strokes.mapIndexed { i, st -> if (i == ref.index) st.copy(color = color) else st })
    is ItemRef.Text -> copy(texts = texts.map { if (it.id == ref.id) it.copy(color = color) else it })
    is ItemRef.Measure -> copy(measurements = measurements.map { if (it.id == ref.id) it.copy(argb = color.toArgb()) else it })
    is ItemRef.Shape -> copy(shapes = shapes.map { if (it.id == ref.id) it.copy(argb = color.toArgb()) else it })
    is ItemRef.Image -> this
}
