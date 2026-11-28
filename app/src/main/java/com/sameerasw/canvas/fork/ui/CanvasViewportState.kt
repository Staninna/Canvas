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

/**
 * The camera over the infinite canvas: a uniform [scale] plus a translation in screen pixels.
 *
 * screen = world * scale + offset
 */
@Stable
class CanvasViewportState {
    var scale by mutableFloatStateOf(1f)
        private set
    var offsetX by mutableFloatStateOf(0f)
        private set
    var offsetY by mutableFloatStateOf(0f)
        private set

    /** Where "reset view" goes: 100% at the origin, or the photo fitted to the screen. */
    var homeScale by mutableFloatStateOf(1f)
        private set
    var homeX by mutableFloatStateOf(0f)
        private set
    var homeY by mutableFloatStateOf(0f)
        private set

    /** True when the view is anywhere other than the home position. */
    val isTransformed: Boolean by derivedStateOf {
        abs(scale / homeScale - 1f) > 0.005f || abs(offsetX - homeX) > 0.5f || abs(offsetY - homeY) > 0.5f
    }

    /** Zoom level relative to home as a whole percentage, for display. */
    val zoomPercent: Int by derivedStateOf { (scale / homeScale * 100f).toInt() }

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
        }
    }

    fun toWorld(screen: Offset): Offset =
        Offset((screen.x - offsetX) / scale, (screen.y - offsetY) / scale)

    fun toScreen(world: Offset): Offset =
        Offset(world.x * scale + offsetX, world.y * scale + offsetY)

    fun panBy(delta: Offset) {
        offsetX += delta.x
        offsetY += delta.y
    }

    /**
     * Apply one step of a pinch: zoom by [zoom] around [centroid] (the world point under the
     * fingers stays under the fingers), then move by [pan]. Zoom is 1:1 with finger spread.
     */
    fun transform(centroid: Offset, pan: Offset, zoom: Float) {
        val oldScale = scale
        val newScale = (oldScale * zoom).coerceIn(MIN_SCALE, MAX_SCALE)
        val worldX = (centroid.x - offsetX) / oldScale
        val worldY = (centroid.y - offsetY) / oldScale
        scale = newScale
        offsetX = centroid.x - worldX * newScale + pan.x
        offsetY = centroid.y - worldY * newScale + pan.y
    }

    /** Spring back to the home view. */
    suspend fun animateReset() {
        val fromScale = scale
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
            offsetX = fromX + (homeX - fromX) * t
            offsetY = fromY + (homeY - fromY) * t
        }
    }

    companion object {
        const val MIN_SCALE = 0.1f
        const val MAX_SCALE = 10f
    }
}

@Composable
fun rememberCanvasViewportState(): CanvasViewportState = remember { CanvasViewportState() }
