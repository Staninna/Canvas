package com.sameerasw.canvas.fork.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The camera over the infinite canvas: a uniform [scale], a turn of [rotation] degrees
 * (clockwise) and a translation in screen pixels.
 *
 * screen = rotate(world * scale, rotation) + offset
 */
@Stable
class CanvasViewportState {
    var scale by mutableFloatStateOf(1f)
        private set
    var offsetX by mutableFloatStateOf(0f)
        private set
    var offsetY by mutableFloatStateOf(0f)
        private set

    /** How far the canvas is turned, in degrees within (-180, 180]. */
    var rotation by mutableFloatStateOf(0f)
        private set

    /** Where "reset view" goes: 100% at the origin, or the photo fitted to the screen; never turned. */
    var homeScale by mutableFloatStateOf(1f)
        private set
    var homeX by mutableFloatStateOf(0f)
        private set
    var homeY by mutableFloatStateOf(0f)
        private set

    /** True when the view is anywhere other than the home position. */
    val isTransformed: Boolean by derivedStateOf {
        abs(scale / homeScale - 1f) > 0.005f || abs(offsetX - homeX) > 0.5f || abs(offsetY - homeY) > 0.5f ||
            abs(rotation) > 0.05f
    }

    /** Zoom level relative to home as a whole percentage, for display. */
    val zoomPercent: Int by derivedStateOf { (scale / homeScale * 100f).toInt() }

    /** Rotation as whole degrees, for display. */
    val rotationDegrees: Int by derivedStateOf { rotation.roundToInt() }

    val isRotated: Boolean get() = abs(rotation) > 0.05f

    // Pinch state: rotation starts only after a deliberate twist, so zooming never tilts the page
    private var gestureTwist = 0f
    private var gestureRotating = false
    private var gestureStartRotation = 0f

    /**
     * Makes the view that shows the world area [worldW] x [worldH] at ([left], [top]) (the photos)
     * whole and centered inside the screen area left free by the toolbars the new home. With
     * [jump] the view goes there at once; otherwise call [animateReset] to glide there.
     */
    fun fitHome(
        worldW: Float,
        worldH: Float,
        viewW: Float,
        viewH: Float,
        top: Float,
        bottom: Float,
        side: Float,
        left: Float = 0f,
        worldTop: Float = 0f,
        jump: Boolean = true
    ) {
        if (worldW <= 0f || worldH <= 0f || viewW <= 0f || viewH <= 0f) return
        val availW = (viewW - side * 2f).coerceAtLeast(1f)
        val availH = (viewH - top - bottom).coerceAtLeast(1f)
        val s = minOf(availW / worldW, availH / worldH).coerceIn(MIN_SCALE, MAX_SCALE)
        homeScale = s
        homeX = side + (availW - worldW * s) / 2f - left * s
        homeY = top + (availH - worldH * s) / 2f - worldTop * s
        if (jump) {
            scale = homeScale
            offsetX = homeX
            offsetY = homeY
            rotation = 0f
        }
    }

    private fun rotate(p: Offset, degrees: Float): Offset {
        if (degrees == 0f) return p
        val r = Math.toRadians(degrees.toDouble())
        val c = cos(r).toFloat()
        val s = sin(r).toFloat()
        return Offset(p.x * c - p.y * s, p.x * s + p.y * c)
    }

    fun toWorld(screen: Offset): Offset {
        val p = rotate(Offset(screen.x - offsetX, screen.y - offsetY), -rotation)
        return Offset(p.x / scale, p.y / scale)
    }

    fun toScreen(world: Offset): Offset {
        val p = rotate(Offset(world.x * scale, world.y * scale), rotation)
        return Offset(p.x + offsetX, p.y + offsetY)
    }

    /** A movement on screen as a movement on the page. */
    fun toWorldDelta(screenDelta: Offset): Offset {
        val p = rotate(screenDelta, -rotation)
        return Offset(p.x / scale, p.y / scale)
    }

    fun panBy(delta: Offset) {
        offsetX += delta.x
        offsetY += delta.y
    }

    /** Call when two fingers land: starts a fresh pinch. */
    fun beginGesture() {
        gestureTwist = 0f
        gestureRotating = false
        gestureStartRotation = rotation
    }

    /**
     * Apply one step of a pinch: zoom by [zoom] and turn by [twist] degrees around [centroid] (the
     * page point under the fingers stays under the fingers), then move by [pan]. Zoom is 1:1 with
     * finger spread. Turning starts after a deliberate twist and snaps to quarter turns.
     */
    fun transform(centroid: Offset, pan: Offset, zoom: Float, twist: Float = 0f) {
        val world = toWorld(centroid)
        scale = (scale * zoom).coerceIn(MIN_SCALE, MAX_SCALE)
        if (twist.isFinite()) gestureTwist += twist
        if (!gestureRotating && abs(gestureTwist) > ROTATE_START_DEGREES) gestureRotating = true
        if (gestureRotating) {
            // Start turning from where the twist crossed the threshold, without a jump
            val twisted = gestureTwist - Math.copySign(ROTATE_START_DEGREES, gestureTwist)
            rotation = normalize(snap(gestureStartRotation + twisted))
        }
        val p = rotate(Offset(world.x * scale, world.y * scale), rotation)
        offsetX = centroid.x - p.x + pan.x
        offsetY = centroid.y - p.y + pan.y
    }

    private fun snap(degrees: Float): Float {
        val quarter = (degrees / 90f).roundToInt() * 90f
        return if (abs(degrees - quarter) < SNAP_DEGREES) quarter else degrees
    }

    private fun normalize(degrees: Float): Float {
        var d = degrees % 360f
        if (d > 180f) d -= 360f
        if (d <= -180f) d += 360f
        return d
    }

    /** Spring back to the home view, turning the page level again. */
    suspend fun animateReset() {
        val fromScale = scale
        val fromRotation = rotation
        // Keep the screen center on the same page point while turning, then glide home
        val fromX = offsetX
        val fromY = offsetY
        animate(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = Spring.StiffnessMediumLow
            )
        ) { t, _ ->
            scale = fromScale + (homeScale - fromScale) * t
            rotation = fromRotation * (1f - t)
            offsetX = fromX + (homeX - fromX) * t
            offsetY = fromY + (homeY - fromY) * t
        }
        rotation = 0f
    }

    companion object {
        const val MIN_SCALE = 0.1f
        const val MAX_SCALE = 10f
        private const val ROTATE_START_DEGREES = 12f
        private const val SNAP_DEGREES = 4f
    }
}

@Composable
fun rememberCanvasViewportState(): CanvasViewportState = remember { CanvasViewportState() }
