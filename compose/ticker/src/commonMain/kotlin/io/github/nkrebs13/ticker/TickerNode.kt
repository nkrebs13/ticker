package io.github.nkrebs13.ticker

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.SemanticsModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.invalidateMeasurement
import androidx.compose.ui.node.invalidateSemantics
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

internal data class TickerElement(
    private val text: AnnotatedString,
    private val value: Comparable<*>?,
    private val style: TextStyle,
    private val color: ColorProducer?,
    private val direction: TickerDirection,
    private val animationSpec: FiniteAnimationSpec<Float>,
    private val measurer: TextMeasurer,
) : ModifierNodeElement<TickerNode>() {
    override fun create() = TickerNode(text, value, style, color, direction, animationSpec, measurer)

    override fun update(node: TickerNode) = node.update(text, value, style, color, direction, animationSpec, measurer)

    override fun InspectorInfo.inspectableProperties() {
        name = "ticker"
        properties["text"] = text
        properties["style"] = style
        properties["direction"] = direction
    }
}

/**
 * Measures, animates and draws a ticker without recomposing.
 *
 * The text is laid out once per change, and that layout says where every column ends up. Columns then travel from where
 * they are to where the layout wants them. Once they arrive, the layout itself is drawn.
 */
internal class TickerNode(
    private var text: AnnotatedString,
    private var value: Comparable<*>?,
    private var style: TextStyle,
    private var color: ColorProducer?,
    private var direction: TickerDirection,
    private var animationSpec: FiniteAnimationSpec<Float>,
    private var measurer: TextMeasurer,
) : Modifier.Node(),
    LayoutModifierNode,
    DrawModifierNode,
    SemanticsModifierNode {
    override val shouldAutoInvalidate get() = false

    private var glyphs: Glyphs? = null
    private var layout: TextLayoutResult? = null
    private var laidOutText = AnnotatedString("")
    private var laidOutValue: Comparable<*>? = null
    private var cells = emptyList<Cell>()
    private var columns = emptyList<Column>()
    private val leaving = mutableListOf<Column>()
    private val width = Motion(0f)
    private var job: Job? = null
    private var frameNanos = 0L

    fun update(
        text: AnnotatedString,
        value: Comparable<*>?,
        style: TextStyle,
        color: ColorProducer?,
        direction: TickerDirection,
        animationSpec: FiniteAnimationSpec<Float>,
        measurer: TextMeasurer,
    ) {
        val textChanged = text != this.text
        val layoutChanged = !style.hasSameLayoutAffectingAttributes(this.style) || measurer != this.measurer
        this.text = text
        this.value = value
        this.style = style
        this.color = color
        this.direction = direction
        this.animationSpec = animationSpec
        this.measurer = measurer
        if (layoutChanged) glyphs = null
        if (text == laidOutText) laidOutValue = value
        if (textChanged) invalidateSemantics()
        if (textChanged || layoutChanged) invalidateMeasurement()
        invalidateDraw()
    }

    override fun onReset() {
        // A lazy list is about to show another item here, and its text must not roll in from this one.
        layout = null
    }

    override fun onDetach() {
        layout = null
        job = null
    }

    override fun SemanticsPropertyReceiver.applySemantics() {
        text = this@TickerNode.text
    }

    // region Layout

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val layout = updateLayout(this, layoutDirection)
        val contentWidth = if (isLookingAhead) layout.size.width else ceil(width.value).toInt()
        val placeable =
            measurable.measure(
                Constraints.fixed(
                    constraints.constrainWidth(contentWidth),
                    constraints.constrainHeight(layout.size.height),
                ),
            )
        val baselines =
            mapOf<AlignmentLine, Int>(
                FirstBaseline to layout.firstBaseline.roundToInt(),
                LastBaseline to layout.lastBaseline.roundToInt(),
            )
        return layout(placeable.width, placeable.height, baselines) { placeable.place(0, 0) }
    }

    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurable: IntrinsicMeasurable, height: Int) =
        intrinsicWidth()

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurable: IntrinsicMeasurable, height: Int) =
        intrinsicWidth()

    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurable: IntrinsicMeasurable, width: Int) =
        intrinsicHeight()

    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurable: IntrinsicMeasurable, width: Int) =
        intrinsicHeight()

    private fun IntrinsicMeasureScope.intrinsicWidth(): Int {
        val layout = updateLayout(this, layoutDirection)
        return if (isLookingAhead) layout.size.width else ceil(width.value).toInt()
    }

    private fun IntrinsicMeasureScope.intrinsicHeight(): Int = updateLayout(this, layoutDirection).size.height

    private fun updateLayout(density: Density, layoutDirection: LayoutDirection): TextLayoutResult {
        val current = layout
        val reusable = glyphs?.takeIf { it.fits(density, layoutDirection) && current?.hasStaleFonts != true }
        if (current != null && reusable != null && text == laidOutText) return current

        val glyphs = reusable ?: Glyphs(measurer, style, density, layoutDirection)
        val next = glyphs.layout(text)
        if (current == null) {
            place(glyphs, next)
        } else {
            if (text != laidOutText) transition(glyphs, next)
            if (reusable == null) restyle(glyphs, next)
        }
        this.glyphs = glyphs
        layout = next
        laidOutText = text
        laidOutValue = value
        invalidateDraw()
        next.hasStaleFonts // Read here so that a downloadable font causes a new layout when it arrives.
        return next
    }

    private val TextLayoutResult.hasStaleFonts: Boolean get() = multiParagraph.intrinsics.hasStaleResolvedFonts

    /** Shows [layout] at rest. */
    private fun place(glyphs: Glyphs, layout: TextLayoutResult) {
        cells = cellsOf(text)
        columns = cells.map { Column(it, glyphs.boundsOf(it, layout)) }
        leaving.clear()
        width.snapTo(layout.exactWidth)
    }

    /** Moves everything to where a new style puts it. Digits keep rolling. */
    private fun restyle(glyphs: Glyphs, layout: TextLayoutResult) {
        for (column in columns) column.placeAt(glyphs.boundsOf(column.cell, layout))
        leaving.clear()
        width.snapTo(layout.exactWidth)
    }

    /** Sends every column to its place in [layout]. */
    private fun transition(glyphs: Glyphs, layout: TextLayoutResult) {
        val old = columns
        val newCells = cellsOf(text)
        val diff = diff(cells, newCells)
        val way =
            when (direction) {
                TickerDirection.Auto -> valueTrend() ?: diff.trend
                TickerDirection.Up -> 1
                TickerDirection.Down -> -1
                TickerDirection.Shortest -> 0
            }
        val move = Move(animationSpec, way, nowNanos = if (isAnimating) frameNanos else NEXT_FRAME)

        // How far each old column moves, or NaN if it leaves.
        val shifts = FloatArray(old.size) { Float.NaN }

        // What is new appears next to its left neighbor, wherever that is by now.
        var shift = 0f
        columns =
            newCells.mapIndexed { index, cell ->
                val bounds = glyphs.boundsOf(cell, layout)
                val from = diff.from[index]
                if (from < 0) {
                    Column(cell, bounds).apply { enterFrom(bounds.left + shift, move) }
                } else {
                    old[from].apply {
                        shift = left.value + width.value - bounds.right
                        shifts[from] = bounds.right - left.target - width.target
                        moveTo(cell, bounds, move)
                    }
                }
            }

        // What is gone follows its left neighbor while it fades.
        shift = 0f
        for (index in old.indices) {
            if (shifts[index].isNaN()) {
                old[index].leaveTo(old[index].left.target + shift, move)
                leaving += old[index]
            } else {
                shift = shifts[index]
            }
        }

        cells = newCells
        with(move) { width.goTo(layout.exactWidth) }
        run()
    }

    private fun valueTrend(): Int? {
        val new = value ?: return null
        val old = laidOutValue ?: return null
        if (new::class != old::class) return null
        @Suppress("UNCHECKED_CAST")
        return (new as Comparable<Any>).compareTo(old).coerceIn(-1, 1)
    }

    // endregion

    // region Animation

    private val isAnimating: Boolean get() = job?.isActive == true

    private fun run() {
        if (durationScale() == 0f || prefersReducedMotion()) return settle()
        if (isAnimating) return
        job =
            coroutineScope.launch {
                while (isMoving()) withFrameNanos(::onFrame)
            }
    }

    private fun onFrame(nowNanos: Long) {
        val scale = durationScale()
        val oldWidth = ceil(width.value)
        if (scale == 0f) {
            settle()
        } else {
            frameNanos = nowNanos
            width.advanceTo(nowNanos, scale)
            for (column in columns) column.advanceTo(nowNanos, scale)
            for (column in leaving) column.advanceTo(nowNanos, scale)
            leaving.removeAll { !it.alpha.isRunning }
        }
        if (ceil(width.value) != oldWidth) invalidateMeasurement()
        invalidateDraw()
    }

    /** The system's animation speed, which is 0 when the user asked for no motion. */
    private fun durationScale(): Float = coroutineScope.coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f

    private fun isMoving() = width.isRunning || leaving.isNotEmpty() || columns.any { it.isMoving }

    private fun settle() {
        width.settle()
        for (column in columns) column.settle()
        leaving.clear()
    }

    // endregion

    // region Drawing

    override fun ContentDrawScope.draw() {
        val layout = layout ?: return
        val glyphs = glyphs ?: return
        val space = size.width - width.value
        val isTooNarrow = space <= -1f
        val align = if (isTooNarrow) TextAlign.Start else style.textAlign
        val x = space * alignment(align, layout.getParagraphDirection(0))
        clipRect(
            left = if (isTooNarrow) 0f else -UNBOUNDED,
            top = -UNBOUNDED,
            right = if (isTooNarrow) size.width else UNBOUNDED,
            bottom = UNBOUNDED,
        ) {
            val ink = ink(layout, x)
            translate(left = x) { if (isMoving()) drawColumns(glyphs, layout, ink) else drawText(layout, ink) }
        }
    }

    private fun DrawScope.ink(layout: TextLayoutResult, x: Float): Ink {
        val brush = style.brush.takeIf { color == null } as? ShaderBrush
        val space = Size(maxOf(size.width, width.value), layout.size.height.toFloat())
        val color = color?.invoke()?.takeIf { it.isSpecified } ?: style.color.takeOrElse { Color.Black }
        return Ink(color, brush?.let { SharedBrush(it, space, x) })
    }

    private fun DrawScope.drawColumns(glyphs: Glyphs, layout: TextLayoutResult, ink: Ink) {
        val baseline = layout.firstBaseline
        if (style.background.isSpecified && layout.exactWidth > 0f) {
            // The resting text without its ink, stretched to the current width.
            scale(scaleX = width.value / layout.exactWidth, scaleY = 1f, pivot = Offset.Zero) {
                drawText(layout, Color.Transparent, shadow = Shadow.None, textDecoration = TextDecoration.None)
            }
        }
        for (column in columns) {
            if (!column.isRolling) drawSlot(glyphs, baseline, column, column.slot.roundToInt(), ink)
        }
        val window = glyphs.window(width.value, baseline)
        drawLayer(window) {
            for (column in columns) if (column.isRolling) drawReel(glyphs, baseline, column, ink)
            for (column in leaving) drawReel(glyphs, baseline, column, ink)
            // Reaches past the layer, whose edges may fall between pixels.
            val cover = window.inflate(2f)
            drawRect(glyphs.fade(window), cover.topLeft, cover.size, blendMode = BlendMode.DstIn)
        }
    }

    private fun DrawScope.drawReel(glyphs: Glyphs, baseline: Float, column: Column, ink: Ink) {
        val slot = floor(column.slot).toInt()
        drawSlot(glyphs, baseline, column, slot, ink)
        drawSlot(glyphs, baseline, column, slot + 1, ink)
    }

    private fun DrawScope.drawSlot(glyphs: Glyphs, baseline: Float, column: Column, slot: Int, ink: Ink) {
        val glyph = glyphs[column.textAt(slot) ?: return]
        val x = column.left.value + (column.width.value - glyph.size.width) / 2
        val y = baseline - glyph.firstBaseline + (slot - column.slot) * glyphs.pitch
        drawText(glyph, ink, Offset(x, y), column.alpha.value.coerceIn(0f, 1f))
    }

    /** What doesn't affect layout comes from the current style, because [text] may have been laid out with another. */
    private fun DrawScope.drawText(
        text: TextLayoutResult,
        ink: Ink,
        topLeft: Offset = Offset.Zero,
        alpha: Float = 1f,
    ) {
        val shadow = style.shadow ?: Shadow.None
        val decoration = style.textDecoration ?: TextDecoration.None
        val drawStyle = style.drawStyle ?: Fill
        if (ink.brush == null) {
            val color = ink.color.copy(alpha = ink.color.alpha * alpha)
            drawText(text, color, topLeft, shadow = shadow, textDecoration = decoration, drawStyle = drawStyle)
        } else {
            val total = if (style.alpha.isNaN()) alpha else style.alpha * alpha
            drawText(text, ink.brush.at(topLeft), topLeft, total, shadow, decoration, drawStyle)
        }
    }

    private inline fun DrawScope.drawLayer(bounds: Rect, content: DrawScope.() -> Unit) {
        drawIntoCanvas { it.saveLayer(bounds, LayerPaint) }
        content()
        drawIntoCanvas { it.restore() }
    }

    // endregion
}

private class Ink(val color: Color, val brush: SharedBrush?)

/** A brush that spans the whole ticker, of which every glyph shows its part. */
private class SharedBrush(private val brush: ShaderBrush, private val space: Size, private val x: Float) {
    fun at(offset: Offset): Brush {
        val shifted = object : ShaderBrush() {
            override fun createShader(size: Size) = brush.createShader(space)
        }
        shifted.transform = Matrix().apply {
            translate(-x - offset.x, -offset.y)
            brush.transform?.let { this *= it }
        }
        // Text ignores the transform of a brush, but not that of a shader.
        val shader = Paint().also { shifted.applyTo(space, it, 1f) }.shader
        return if (shader == null) brush else ShaderBrush(shader)
    }
}

/** The share of the free space that goes on the left. */
private fun alignment(align: TextAlign, direction: ResolvedTextDirection): Float = when (align) {
    TextAlign.Left -> 0f
    TextAlign.Center -> 0.5f
    TextAlign.Right -> 1f
    TextAlign.End -> if (direction == ResolvedTextDirection.Rtl) 0f else 1f
    else -> if (direction == ResolvedTextDirection.Rtl) 1f else 0f
}

private val LayerPaint = Paint()
private const val UNBOUNDED = 1e6f
