package io.github.nkrebs13.ticker

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer

/**
 * Text whose digits roll when it changes.
 *
 * Pass text the way you want it to read, in any currency, locale or unit. Digits roll in the direction the number
 * moved, and a change midway keeps the speed of the roll. At rest it looks like `BasicText`.
 *
 * ```
 * Ticker("$1,234.56", style = MaterialTheme.typography.displayLarge)
 * ```
 *
 * @param text what to show, on one line.
 * @param style how to show it. Like `BasicText`, it is black unless you set a color. Underlines and shadows roll with
 * their digits.
 * @param color overrides the color of [style]. It is read while drawing, so animating it doesn't recompose.
 * @param direction which way digits roll.
 * @param animationSpec how digits move and how the width follows.
 */
@Composable
public fun Ticker(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = TextStyle.Default,
    color: ColorProducer? = null,
    direction: TickerDirection = TickerDirection.Auto,
    animationSpec: FiniteAnimationSpec<Float> = TickerDefaults.AnimationSpec,
) {
    Ticker(AnnotatedString(text), null, modifier, style, color, direction, animationSpec)
}

/**
 * Styled text whose digits roll when it changes, such as a price with small cents.
 *
 * @param text what to show, on one line. Its paragraph styles and links have no effect.
 */
@Composable
public fun Ticker(
    text: AnnotatedString,
    modifier: Modifier = Modifier,
    style: TextStyle = TextStyle.Default,
    color: ColorProducer? = null,
    direction: TickerDirection = TickerDirection.Auto,
    animationSpec: FiniteAnimationSpec<Float> = TickerDefaults.AnimationSpec,
) {
    Ticker(text, null, modifier, style, color, direction, animationSpec)
}

/**
 * Formats [value] and rolls its digits when it changes.
 *
 * Use this when the text alone can't tell which way the number moved: `999K` to `1.2M`, `1.125` (one, or a thousand?) to
 * `2`, or a date.
 *
 * ```
 * Ticker(followers, format = ::compact)
 * ```
 *
 * @param format turns [value] into the text to show, on one line.
 */
@Composable
public fun <T : Comparable<T>> Ticker(
    value: T,
    format: (T) -> String,
    modifier: Modifier = Modifier,
    style: TextStyle = TextStyle.Default,
    color: ColorProducer? = null,
    direction: TickerDirection = TickerDirection.Auto,
    animationSpec: FiniteAnimationSpec<Float> = TickerDefaults.AnimationSpec,
) {
    Ticker(AnnotatedString(format(value)), value, modifier, style, color, direction, animationSpec)
}

@Composable
private fun Ticker(
    text: AnnotatedString,
    value: Comparable<*>?,
    modifier: Modifier,
    style: TextStyle,
    color: ColorProducer?,
    direction: TickerDirection,
    animationSpec: FiniteAnimationSpec<Float>,
) {
    val measurer = rememberTextMeasurer(cacheSize = 0)
    Layout(
        modifier = modifier.then(TickerElement(text, value, style, color, direction, animationSpec, measurer)),
        measurePolicy = EmptyMeasurePolicy,
    )
}

/** Which way digits roll. */
public enum class TickerDirection {
    /** Up when the number grows, down when it shrinks. */
    Auto,

    /** Always up. */
    Up,

    /** Always down. */
    Down,

    /** Whichever way is closest, each digit on its own. */
    Shortest,
}

public object TickerDefaults {
    /** A spring that settles without bouncing. */
    public val AnimationSpec: FiniteAnimationSpec<Float> =
        spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = 140f,
        )
}

private val EmptyMeasurePolicy =
    MeasurePolicy { _, constraints ->
        layout(constraints.minWidth, constraints.minHeight) {}
    }
