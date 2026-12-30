package io.github.nkrebs13.ticker

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.resolveDefaults
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextMotion
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection

/** Text and single glyphs, laid out in one style. */
internal class Glyphs(
    private val measurer: TextMeasurer,
    style: TextStyle,
    density: Density,
    private val layoutDirection: LayoutDirection,
) {
    private val density = Density(density.density, density.fontScale)

    // Animated text motion puts glyphs between pixels, so they glide instead of snapping.
    private val style =
        style.merge(textAlign = TextAlign.Left, textMotion = style.textMotion ?: TextMotion.Animated)
    private val glyphStyle = this.style.copy(background = Color.Unspecified)
    private val cache = HashMap<AnnotatedString, TextLayoutResult>()
    private val fontSize =
        with(density) {
            val size = resolveDefaults(style, layoutDirection).fontSize
            val default = resolveDefaults(TextStyle.Default, layoutDirection).fontSize
            if (size.isEm) default.toPx() * size.value else size.toPx()
        }

    /** Distance between two digits on a reel. */
    val pitch = fontSize * 1.1f
    private val fadeHeight = fontSize * 0.2f

    fun fits(density: Density, layoutDirection: LayoutDirection): Boolean = this.density.density == density.density &&
        this.density.fontScale == density.fontScale &&
        this.layoutDirection == layoutDirection

    /** A single glyph, without the background, which doesn't roll. */
    operator fun get(text: AnnotatedString): TextLayoutResult {
        if (cache.size > 100) cache.clear() // Digits are few, but words could be anything.
        return cache.getOrPut(text) { layout(text, glyphStyle) }
    }

    fun layout(text: AnnotatedString, style: TextStyle = this.style): TextLayoutResult = measurer.measure(
        text = text,
        style = style,
        softWrap = false,
        maxLines = 1,
        layoutDirection = layoutDirection,
        density = density,
    )

    /** Where [cell] is in [layout]. Only the left and right are meaningful. */
    fun boundsOf(cell: Cell, layout: TextLayoutResult): Rect {
        var left = Float.POSITIVE_INFINITY
        var right = Float.NEGATIVE_INFINITY
        for (offset in cell.start until cell.end) {
            val box = layout.getBoundingBox(offset)
            left = minOf(left, box.left, box.right)
            right = maxOf(right, box.left, box.right)
        }
        // Where the direction changes, Android puts the first edge of a run far off, and the last one too.
        if (layout.layoutInput.text.any { it in RIGHT_TO_LEFT }) return correct(cell, layout, left, right)
        return Rect(left, 0f, right, 0f)
    }

    private fun correct(cell: Cell, layout: TextLayoutResult, boxLeft: Float, boxRight: Float): Rect {
        var left = boxLeft
        var right = boxRight
        val width = this[AnnotatedString(cell.text, cell.styles)].exactWidth
        if (right - left > width * 1.5f) {
            val direction = layout.getBidiRunDirection(cell.start)
            val isLtr = direction == ResolvedTextDirection.Ltr
            val end = layout.layoutInput.text.length
            val isFirst = cell.start == 0 || layout.getBidiRunDirection(cell.start - 1) != direction
            val isLast = cell.end == end || layout.getBidiRunDirection(cell.end) != direction
            val box = layout.getBoundingBox(if (isFirst) cell.end - 1 else cell.start)
            when {
                isFirst && isLast && isLtr -> left = box.right
                isFirst == isLtr -> left = box.right - width
                else -> left = box.left
            }
            right = left + width
        }
        return Rect(left, 0f, right, 0f)
    }

    /** The window through which reels are seen. It fades at the top and bottom, clear of a digit at rest. */
    fun window(width: Float, baseline: Float) = Rect(
        left = -fontSize,
        top = baseline - fontSize * 0.78f - fadeHeight,
        right = width + fontSize * 4,
        bottom = baseline + fontSize * 0.16f + fadeHeight,
    )

    fun fade(window: Rect): Brush {
        val fade = fadeHeight / window.height
        return Brush.verticalGradient(
            0f to Color.Transparent,
            fade to Color.Black,
            1f - fade to Color.Black,
            1f to Color.Transparent,
            startY = window.top,
            endY = window.bottom,
        )
    }
}

/** The width before rounding up to whole pixels, where the line can tell. */
internal val TextLayoutResult.exactWidth: Float
    get() = getLineRight(0).takeIf { size.width - it in 0f..1f } ?: size.width.toFloat()

/** Hebrew, Arabic and their neighbors. */
private val RIGHT_TO_LEFT = '\u0590'..'\u08FF'
