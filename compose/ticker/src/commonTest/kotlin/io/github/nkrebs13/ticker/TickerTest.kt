package io.github.nkrebs13.ticker

import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getAlignmentLinePosition
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextMotion
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.size
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.width
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class TickerTest {
    private var text by mutableStateOf("$999.99")
    private val style = TextStyle(fontSize = 40.sp, textMotion = TextMotion.Animated)

    @Test
    fun looks_like_basic_text_at_rest() = runComposeUiTest {
        val gradient = Brush.horizontalGradient(listOf(Color.Red, Color.Blue))
        val styles = listOf(
            style,
            style.copy(textMotion = TextMotion.Static),
            style.copy(color = Color.Red, letterSpacing = 4.sp, lineHeight = 60.sp),
            style.copy(background = Color.Yellow, textDecoration = TextDecoration.Underline),
            style.copy(brush = gradient),
        )
        setContent {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                styles.forEachIndexed { index, style ->
                    Ticker(text, Modifier.testTag("ticker$index"), style)
                    BasicText(text, Modifier.testTag("text$index"), style)
                }
                Ticker(text, Modifier.width(300.dp).testTag("tickerWide"), style.copy(brush = gradient))
                BasicText(text, Modifier.width(300.dp).testTag("textWide"), style.copy(brush = gradient))
            }
        }
        for (round in 1..2) {
            for (index in styles.indices.map { "$it" } + "Wide") {
                assertSamePixels("ticker$index", "text$index")
            }
            text = "$1,234.56"
            waitForIdle()
        }
    }

    @Test
    fun a_gradient_spans_its_space_while_digits_roll() = runComposeUiTest {
        mainClock.autoAdvance = false
        val gradient = style.copy(brush = Brush.horizontalGradient(listOf(Color.Red, Color.Blue)))
        setContent {
            Column {
                Ticker(text, Modifier.testTag("tight"), gradient)
                Ticker(text, Modifier.width(300.dp).testTag("wide"), gradient.copy(textAlign = TextAlign.Center))
            }
        }
        text = "$888.88"
        mainClock.advanceTimeBy(150)
        for (tag in listOf("tight", "wide")) {
            val pixels = onNodeWithTag(tag).captureToImage().toPixelMap()
            var solid = 0
            for (x in 0 until pixels.width) {
                for (y in 0 until pixels.height) {
                    val color = pixels[x, y]
                    if (color.alpha < 1f) continue
                    solid++
                    assertEquals(x / pixels.width.toFloat(), color.blue, absoluteTolerance = 0.03f, "$tag at $x")
                }
            }
            assertTrue(solid > 100, "$tag is visible")
        }
    }

    @Test
    fun empty_text_with_a_gradient() = runComposeUiTest {
        text = ""
        val gradient = style.copy(brush = Brush.verticalGradient(listOf(Color.Red, Color.Blue)))
        setContent { Ticker(text, Modifier.testTag("ticker"), gradient) }
        waitForIdle()
        text = "5"
        waitForIdle()
        onNodeWithTag("ticker").assertExists()
    }

    @Test
    fun styled_text() = runComposeUiTest {
        fun price(dollars: String, cents: String) = buildAnnotatedString {
            withStyle(SpanStyle(color = Color.Red, fontSize = 20.sp)) { append("$") }
            append(dollars)
            withStyle(SpanStyle(fontSize = 20.sp, baselineShift = BaselineShift.Superscript)) { append(cents) }
        }
        var price by mutableStateOf(price("999", "99"))
        setContent {
            Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
                Ticker(price, Modifier.testTag("ticker"), style)
                BasicText(price, Modifier.testTag("text"), style)
            }
        }
        assertSamePixels("ticker", "text")
        price = price("1,234", "56")
        waitForIdle()
        assertSamePixels("ticker", "text")
    }

    @Test
    fun rolls_then_settles() = runComposeUiTest {
        mainClock.autoAdvance = false
        setContent { Ticker(text, Modifier.testTag("ticker"), style) }
        val narrow = widthOf("ticker")

        text = "$1,000.00"
        mainClock.advanceTimeBy(150)
        val rolling = widthOf("ticker")
        mainClock.advanceTimeBy(3_000)
        val wide = widthOf("ticker")

        assertTrue(narrow < rolling && rolling < wide, "$narrow < $rolling < $wide")
        mainClock.advanceTimeByFrame()
        assertEquals(wide, widthOf("ticker"))
    }

    @Test
    fun does_not_recompose_while_rolling() = runComposeUiTest {
        var reads = 0
        var color by mutableStateOf(Color.Black)
        setContent { Ticker(text.length, { text.also { reads++ } }, style = style, color = { color }) }
        waitForIdle()
        assertEquals(1, reads)
        text = "$1,000.00"
        color = Color.Green
        waitForIdle()
        assertEquals(2, reads, "Ticker formats its value on each composition")
    }

    @Test
    fun measures_like_basic_text_in_intrinsic_layouts() = runComposeUiTest {
        setContent {
            Column(Modifier.width(IntrinsicSize.Max).testTag("tickerColumn")) { Ticker(text, style = style) }
            Column(Modifier.width(IntrinsicSize.Max).testTag("textColumn")) { BasicText(text, style = style) }
            Row(Modifier.height(IntrinsicSize.Min).testTag("tickerRow")) { Ticker(text, style = style) }
            Row(Modifier.height(IntrinsicSize.Min).testTag("textRow")) { BasicText(text, style = style) }
        }
        for (layout in listOf("Column", "Row")) {
            assertEquals(boundsOf("text$layout").size, boundsOf("ticker$layout").size)
        }
    }

    @Test
    fun tells_lookahead_the_final_size() = runComposeUiTest {
        mainClock.autoAdvance = false
        val widths = mutableListOf<Int>()
        setContent {
            LookaheadScope {
                val spy = Modifier.layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints)
                    if (isLookingAhead) widths += placeable.width
                    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                }
                Ticker(text, spy, style)
            }
        }
        text = "$1,000.00"
        mainClock.advanceTimeBy(3_000)
        assertEquals(2, widths.distinct().size, "$widths")
    }

    @Test
    fun reads_the_final_text_to_accessibility_services() = runComposeUiTest {
        mainClock.autoAdvance = false
        setContent { Ticker(text) }
        text = "$1,000.00"
        mainClock.advanceTimeBy(50)
        onNodeWithText("$1,000.00").assertExists()
    }

    @Test
    fun shares_its_baseline() = runComposeUiTest {
        setContent {
            Row {
                Ticker(text, Modifier.alignByBaseline().testTag("ticker"), style)
                BasicText("each", Modifier.alignByBaseline().testTag("text"), TextStyle(fontSize = 12.sp))
            }
        }

        fun baselineOf(tag: String) = onNodeWithTag(tag).run {
            getUnclippedBoundsInRoot().top + getAlignmentLinePosition(FirstBaseline)
        }
        assertEquals(baselineOf("text").value, baselineOf("ticker").value, absoluteTolerance = 1f)
    }

    @Test
    fun aligns_text_in_a_wider_space() = runComposeUiTest {
        val aligns = listOf(TextAlign.Start, TextAlign.Center, TextAlign.End)
        val arabic = style.copy(textDirection = TextDirection.Content)
        setContent {
            Column {
                for (direction in LayoutDirection.entries) {
                    CompositionLocalProvider(LocalLayoutDirection provides direction) {
                        for (align in aligns) {
                            val aligned = style.copy(textAlign = align)
                            Ticker(text, Modifier.width(300.dp).testTag("ticker$direction$align"), aligned)
                            BasicText(text, Modifier.width(300.dp).testTag("text$direction$align"), aligned)
                        }
                    }
                }
            }
        }
        for (direction in LayoutDirection.entries) {
            for (align in aligns) assertSamePixels("ticker$direction$align", "text$direction$align")
        }
    }

    @Test
    fun a_new_style_applies_at_once() = runComposeUiTest {
        var size by mutableStateOf(20.sp)
        mainClock.autoAdvance = false
        setContent {
            Column {
                Ticker(text, Modifier.testTag("ticker"), style.copy(fontSize = size))
                BasicText(text, Modifier.testTag("text"), style.copy(fontSize = size))
            }
        }
        size = 40.sp
        mainClock.advanceTimeByFrame()
        assertSamePixels("ticker", "text")
    }

    @Test
    fun a_recycled_list_item_does_not_roll() = runComposeUiTest {
        var first by mutableStateOf(0)
        setContent {
            val state = rememberLazyListState()
            LaunchedEffect(first) { state.scrollToItem(first) }
            LazyColumn(Modifier.width(300.dp).height(300.dp), state) {
                items((0..99).toList()) { Ticker("${it * 1_111}", Modifier.testTag("$it"), style) }
            }
        }
        // Items are recycled from the second jump on.
        for (item in listOf(60, 30, 80)) {
            waitForIdle()
            mainClock.autoAdvance = false
            first = item
            repeat(2) { mainClock.advanceTimeByFrame() }
            val fresh = onNodeWithTag("$item").captureToImage().toPixelMap()
            mainClock.advanceTimeBy(3_000)
            val later = onNodeWithTag("$item").captureToImage().toPixelMap()
            assertTrue(fresh.buffer.contentEquals(later.buffer), "item $item rolled in")
            mainClock.autoAdvance = true
        }
    }

    @Test
    fun the_value_decides_the_direction_when_the_text_cannot() = runComposeUiTest {
        var followers by mutableStateOf(999_000)
        val compact = { value: Int -> if (value < 1_000_000) "${value / 1000}K" else "${value / 1_000_000}M" }
        text = compact(followers)
        mainClock.autoAdvance = false
        setContent {
            // Rolling digits reach past their line, so the lines need room between them.
            Column(verticalArrangement = Arrangement.spacedBy(40.dp)) {
                Ticker(followers, compact, Modifier.testTag("value"), style)
                Ticker(text, Modifier.testTag("up"), style, direction = TickerDirection.Up)
                Ticker(text, Modifier.testTag("auto"), style)
            }
        }
        followers = 2_000_000
        text = compact(followers)
        mainClock.advanceTimeBy(150)
        assertSamePixels("value", "up")
        assertNotEquals(0, pixelDifference("value", "auto"), "the text alone reads as 999 to 2")
    }

    @Test
    fun a_bouncy_animation_on_shrinking_text_is_fine() = runComposeUiTest {
        setContent { Ticker(text, Modifier.testTag("ticker"), style, animationSpec = spring(dampingRatio = 0.1f)) }
        for (next in listOf("5", "$1,234,567.89", "", "5")) {
            text = next
            waitForIdle()
        }
        onNodeWithTag("ticker").assertExists()
    }

    @Test
    fun any_text_is_fine() = runComposeUiTest {
        setContent { Ticker(text, Modifier.testTag("ticker"), style) }
        val texts = listOf("", "5", "—", "1e9", "👩🏽‍🚀 3", "٣٫٥", "1.2.3.4", "...", "5\n6", "12:", "  7  ", "")
        for (next in texts) {
            text = next
            waitForIdle()
            onNodeWithTag("ticker").assertExists()
        }
    }

    private fun ComposeUiTest.boundsOf(tag: String) = onNodeWithTag(tag).getUnclippedBoundsInRoot()

    private fun ComposeUiTest.widthOf(tag: String) = boundsOf(tag).width

    /** The largest difference in any color channel, or null if the sizes differ. */
    private fun ComposeUiTest.pixelDifference(tag: String, other: String): Int? {
        val a = onNodeWithTag(tag).captureToImage().toPixelMap()
        val b = onNodeWithTag(other).captureToImage().toPixelMap()
        if (a.width != b.width || a.height != b.height) return null
        return a.buffer.indices.maxOf { index ->
            (0..24 step 8).maxOf { abs((a.buffer[index] ushr it and 0xFF) - (b.buffer[index] ushr it and 0xFF)) }
        }
    }

    private fun ComposeUiTest.assertSamePixels(tag: String, other: String) {
        val difference = pixelDifference(tag, other)
        // Blending rounds.
        assertTrue(difference != null && difference <= 2, "$tag and $other differ by ${difference ?: "size"}")
    }
}
