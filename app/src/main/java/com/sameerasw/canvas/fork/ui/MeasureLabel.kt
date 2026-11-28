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
}
