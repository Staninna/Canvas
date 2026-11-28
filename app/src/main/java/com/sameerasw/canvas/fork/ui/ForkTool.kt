package com.sameerasw.canvas.fork.ui

import androidx.annotation.Keep

/**
 * The fork's tools: upstream's [com.sameerasw.canvas.model.ToolType] plus the measure tool.
 * Kept separate so upstream's enum stays untouched.
 */
@Keep
enum class ForkTool {
    HAND, PEN, ARROW, SHAPE, TEXT, MEASURE, ERASER
}
