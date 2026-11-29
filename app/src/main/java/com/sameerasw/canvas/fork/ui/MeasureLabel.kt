package com.sameerasw.canvas.fork.ui

import androidx.compose.ui.geometry.Offset
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/**
 * Where a measurement's label goes. Pure geometry (any consistent unit, screen or world), so
 * drawing, tapping and export bounds all agree, and it can be unit tested.
 *
 * The label sits on the middle of the line when the line is long enough to show past both ends
 * of the label. On a shorter line it would hide the line and its end ticks, so it moves beside
 * the line instead, clear of it, keeping the whole dimension visible.
 */
object MeasureLabel {

    /**
     * @property center middle of the label pill
     * @property angleDeg rotation of the label, along the line but never upside down (-90..90]
     * @property beside true when the label was moved off the line because it did not fit on it
     */
    data class Placement(
        val center: Offset,
        val angleDeg: Float,
        val width: Float,
        val height: Float,
        val beside: Boolean
    ) {
        private val rad get() = Math.toRadians(angleDeg.toDouble())

        /** True when [p] is inside the (rotated) label, grown by [slop] on every side. */
        fun contains(p: Offset, slop: Float = 0f): Boolean {
            val dx = p.x - center.x
            val dy = p.y - center.y
            val c = cos(rad).toFloat()
            val s = sin(rad).toFloat()
            val along = dx * c + dy * s
            val across = -dx * s + dy * c
            return abs(along) <= width / 2f + slop && abs(across) <= height / 2f + slop
        }

        fun grown(by: Float): Placement = if (by == 0f) this else copy(width = width + by * 2f, height = height + by * 2f)

        /** The label's four corners, for bounds. */
        fun corners(): List<Offset> {
            val c = cos(rad).toFloat()
            val s = sin(rad).toFloat()
            val hw = width / 2f
            val hh = height / 2f
            return listOf(-hw to -hh, hw to -hh, hw to hh, -hw to hh).map { (x, y) ->
                Offset(center.x + x * c - y * s, center.y + x * s + y * c)
            }
        }
    }

    /** Length of each end tick to either side of the line. */
    fun tickHalf(lineWidth: Float, labelSize: Float): Float = max(lineWidth * 3f, labelSize * 0.35f)

    /**
     * Places a label of [width] x [height] for the line [a]-[b] drawn [lineWidth] thick with end
     * ticks reaching [tickHalf] to either side.
     */
    fun place(
        a: Offset,
        b: Offset,
        width: Float,
        height: Float,
        lineWidth: Float,
        tickHalf: Float,
        viewRotation: Float = 0f
    ): Placement {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val len = hypot(dx, dy)
        // Upright as seen on screen: [viewRotation] is how far the canvas is turned
        var angle = Math.toDegrees(atan2(dy, dx).toDouble()).toFloat() + viewRotation
        angle %= 360f
        if (angle > 180f) angle -= 360f
        if (angle <= -180f) angle += 360f
        if (angle > 90f) angle -= 180f
        if (angle <= -90f) angle += 180f
        angle -= viewRotation
        val mid = Offset((a.x + b.x) / 2f, (a.y + b.y) / 2f)

        // Room needed past each end of the label so the line and both ticks stay clearly visible
        val clearance = max(tickHalf, height * 0.5f) + lineWidth
        val fits = len >= width + 2f * clearance
        if (fits) return Placement(mid, angle, width, height, beside = false)

        // Beside the line, on the label's "up" side, clear of the line and the end ticks
        val rad = Math.toRadians(angle.toDouble())
        val upX = sin(rad).toFloat()
        val upY = -cos(rad).toFloat()
        val gap = height / 2f + max(tickHalf, lineWidth * 2f) + height * 0.2f
        return Placement(Offset(mid.x + upX * gap, mid.y + upY * gap), angle, width, height, beside = true)
    }

    /**
     * Every sensible spot for the label, best first: along the line (middle, then toward either
     * end) when the line is long enough to show past it, then beside the line on either side.
     * [place] is the first of these.
     */
    fun candidates(
        a: Offset,
        b: Offset,
        width: Float,
        height: Float,
        lineWidth: Float,
        tickHalf: Float,
        viewRotation: Float = 0f
    ): List<Placement> {
        val first = place(a, b, width, height, lineWidth, tickHalf, viewRotation)
        val dx = b.x - a.x
        val dy = b.y - a.y
        val len = hypot(dx, dy)
        val angle = first.angleDeg
        val rad = Math.toRadians(angle.toDouble())
        val up = Offset(sin(rad).toFloat(), -cos(rad).toFloat())
        val clearance = max(tickHalf, height * 0.5f) + lineWidth
        val gap = height / 2f + max(tickHalf, lineWidth * 2f) + height * 0.2f
        fun at(t: Float) = Offset(a.x + dx * t, a.y + dy * t)
        val out = mutableListOf(first)
        // Along the line, as long as the line still shows past both ends of the label
        if (len > 0f) {
            for (t in floatArrayOf(0.5f, 0.32f, 0.68f, 0.2f, 0.8f)) {
                val room = len * minOf(t, 1f - t)
                if (room >= width / 2f + clearance) out += Placement(at(t), angle, width, height, beside = false)
            }
        }
        // Beside the line, above and below, in the middle and toward the ends
        for (t in floatArrayOf(0.5f, 0.3f, 0.7f)) {
            for (side in floatArrayOf(1f, -1f)) {
                val c = at(t)
                out += Placement(Offset(c.x + up.x * gap * side, c.y + up.y * gap * side), angle, width, height, beside = true)
            }
        }
        return out.distinctBy { it.center.x.toInt() to it.center.y.toInt() }
    }

    /** True when two labels overlap (both are turned rectangles), with [margin] to spare. */
    fun overlaps(p: Placement, q: Placement, margin: Float = 0f): Boolean {
        val a = p.grown(margin).corners()
        val b = q.corners()
        // Separating axis test over the edge normals of both rectangles
        for (poly in listOf(a, b)) {
            for (i in 0 until 4) {
                val e = poly[(i + 1) % 4] - poly[i]
                val n = Offset(-e.y, e.x)
                val pa = a.map { it.x * n.x + it.y * n.y }
                val pb = b.map { it.x * n.x + it.y * n.y }
                if (pa.max() < pb.min() || pb.max() < pa.min()) return false
            }
        }
        return true
    }

    /** True when the label covers any part of a circle at [c] with radius [r]. */
    fun coversCircle(p: Placement, c: Offset, r: Float): Boolean = p.contains(c, r)

    /**
     * Lays out many labels so none overlaps another or covers one of the [dots] (line ends):
     * each label, in order, takes its first free candidate spot; if none is free it takes the
     * spot that collides least. [inputs] maps an id to that label's candidates.
     */
    fun <K> layout(inputs: List<Pair<K, List<Placement>>>, dots: List<Offset>, dotRadius: Float, margin: Float): Map<K, Placement> {
        val placed = mutableListOf<Placement>()
        val result = LinkedHashMap<K, Placement>()
        for ((key, options) in inputs) {
            if (options.isEmpty()) continue
            var best = options.first()
            var bestHits = Int.MAX_VALUE
            for (o in options) {
                val hits = placed.count { overlaps(o, it, margin) } * 2 + dots.count { coversCircle(o, it, dotRadius) }
                if (hits < bestHits) {
                    best = o
                    bestHits = hits
                    if (hits == 0) break
                }
            }
            placed += best
            result[key] = best
        }
        return result
    }
}
