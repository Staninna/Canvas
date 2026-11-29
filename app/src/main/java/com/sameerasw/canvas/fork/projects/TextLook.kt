package com.sameerasw.canvas.fork.projects

import androidx.annotation.Keep

/**
 * How a text item looks beyond upstream's [com.sameerasw.canvas.data.TextItem] (position, size,
 * colour): its turn, font, style (bold, italic, underline, strike-through), line alignment and
 * background. Kept by text id in
 * [PageContent.textLooks]; a text with no entry is the plain default.
 */
@Keep
data class TextLook(
    /** Degrees clockwise, around the text's top-left corner (its x, y). */
    val angle: Float = 0f,
    val bold: Boolean = false,
    /** How lines line up when there are several: [ALIGN_START], [ALIGN_CENTER] or [ALIGN_END]. */
    val align: String = ALIGN_START,
    /** [BG_NONE], [BG_OUTLINE] (a soft edge in the opposite tone) or [BG_BOX] (a filled label). */
    val background: String = BG_NONE,
    /** [FONT_HAND] (upstream's hand-written font), [FONT_SANS], [FONT_SERIF] or [FONT_MONO]. */
    val font: String = FONT_HAND,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val strike: Boolean = false
) {
    @Suppress("USELESS_ELVIS", "SENSELESS_COMPARISON")
    fun sanitized(): TextLook = TextLook(
        angle = if (angle.isFinite()) normalize(angle) else 0f,
        bold = bold,
        align = align?.takeIf { it in ALIGNS } ?: ALIGN_START,
        background = background?.takeIf { it in BACKGROUNDS } ?: BG_NONE,
        font = font?.takeIf { it in FONTS } ?: FONT_HAND,
        italic = italic,
        underline = underline,
        strike = strike
    )

    val isPlain: Boolean get() = this == TextLook()

    companion object {
        const val ALIGN_START = "start"
        const val ALIGN_CENTER = "center"
        const val ALIGN_END = "end"
        const val BG_NONE = "none"
        const val BG_OUTLINE = "outline"
        const val BG_BOX = "box"
        const val FONT_HAND = "hand"
        const val FONT_SANS = "sans"
        const val FONT_SERIF = "serif"
        const val FONT_MONO = "mono"
        val FONTS = listOf(FONT_HAND, FONT_SANS, FONT_SERIF, FONT_MONO)
        val ALIGNS = listOf(ALIGN_START, ALIGN_CENTER, ALIGN_END)
        val BACKGROUNDS = listOf(BG_NONE, BG_OUTLINE, BG_BOX)

        /** An angle in (-180, 180], so turning back and forth never grows it. */
        fun normalize(deg: Float): Float {
            val a = ((deg % 360f) + 360f) % 360f
            return if (a > 180f) a - 360f else a
        }
    }
}

fun PageContent.textLook(id: Long): TextLook = textLooks[id.toString()] ?: TextLook()

/** The page with text [id] looking like [look] (a plain look leaves no entry). */
fun PageContent.withTextLook(id: Long, look: TextLook): PageContent {
    val key = id.toString()
    val clean = look.sanitized()
    return copy(textLooks = if (clean.isPlain) textLooks - key else textLooks + (key to clean))
}
