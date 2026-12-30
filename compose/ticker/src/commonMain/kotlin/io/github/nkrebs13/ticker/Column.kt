package io.github.nkrebs13.ticker

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.text.AnnotatedString
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/** How columns get to a new text. [way] is 1 for up, -1 for down, 0 for whichever is closest. */
internal class Move(val spec: FiniteAnimationSpec<Float>, val way: Int, val nowNanos: Long) {
    /** Symbols have no closest way, so they go up. */
    val symbolWay: Int get() = if (way < 0) -1 else 1

    fun Motion.goTo(target: Float) = animateTo(target, spec, nowNanos)
}

/**
 * One place in the text and the reel behind it.
 *
 * The reel is endless: digit `d` sits at every slot that ends in `d`, so rolling from 9 to 0 is one step, to slot 10.
 */
internal class Column(cell: Cell, bounds: Rect) {
    var cell = cell
        private set
    val left = Motion(bounds.left)
    val width = Motion(bounds.width)
    val alpha = Motion(1f)
    private val roll = Motion(maxOf(cell.digit, 0) * SLOT)

    // The slots that show something. Symbols have only one.
    private var first = if (cell.isDigit) Int.MIN_VALUE else 0
    private var last = if (cell.isDigit) Int.MAX_VALUE else 0

    /** The slot in view. Between two slots, both are. */
    val slot: Float get() = roll.value / SLOT

    val isRolling: Boolean get() = roll.isRunning
    val isMoving: Boolean get() = roll.isRunning || left.isRunning || width.isRunning || alpha.isRunning

    fun textAt(slot: Int): AnnotatedString? = when {
        slot !in first..last -> null
        cell.isDigit -> AnnotatedString((cell.zero + slot.mod(cell.faces)).toString(), cell.styles)
        else -> AnnotatedString(cell.text, cell.styles)
    }

    fun moveTo(cell: Cell, bounds: Rect, move: Move) = with(move) {
        if (cell.digit != this@Column.cell.digit) {
            if (abs(slot) > FAR) rewind()
            val slot = nextSlot(cell.digit, way)
            first = minOf(first, slot)
            last = maxOf(last, slot)
            roll.goTo(slot * SLOT)
        }
        this@Column.cell = cell
        left.goTo(bounds.left)
        width.goTo(bounds.width)
    }

    /** Rolls in after an empty slot. */
    fun enterFrom(startLeft: Float, move: Move) = with(move) {
        val slot = (roll.target / SLOT).roundToInt()
        if (symbolWay > 0) first = slot else last = slot
        roll.snapTo((slot - symbolWay) * SLOT)
        roll.goTo(slot * SLOT)
        val targetLeft = left.target
        left.snapTo(startLeft)
        left.goTo(targetLeft)
        alpha.snapTo(0f)
        alpha.goTo(1f)
    }

    /** Rolls on from what is in view to an empty slot. */
    fun leaveTo(endLeft: Float, move: Move) = with(move) {
        val exit = if (symbolWay > 0) ceil(slot - ALMOST).toInt() + 1 else floor(slot + ALMOST).toInt() - 1
        if (symbolWay > 0) last = minOf(last, exit - 1) else first = maxOf(first, exit + 1)
        roll.goTo(exit * SLOT)
        left.goTo(endLeft)
        alpha.goTo(0f)
    }

    fun placeAt(bounds: Rect) {
        left.snapTo(bounds.left)
        width.snapTo(bounds.width)
    }

    fun settle() {
        roll.settle()
        left.settle()
        width.settle()
        alpha.settle()
    }

    fun advanceTo(nowNanos: Long, durationScale: Float) {
        roll.advanceTo(nowNanos, durationScale)
        left.advanceTo(nowNanos, durationScale)
        width.advanceTo(nowNanos, durationScale)
        alpha.advanceTo(nowNanos, durationScale)
    }

    /** Turns the reel back to its first round, where slots are still precise. It looks the same there. */
    private fun rewind() {
        val rounds = (slot / cell.faces).toInt() * cell.faces
        roll.shiftBy(-rounds * SLOT)
        first = Int.MIN_VALUE
        last = Int.MAX_VALUE
    }

    /** The closest slot with [digit] in the direction of [way], from what is in view now. */
    private fun nextSlot(digit: Int, way: Int): Int {
        // Half a slot of tolerance: a digit almost in place, or just past it, doesn't go all the way around.
        val from = ceil(slot - 0.5f).toInt()
        val up = from + (digit - from).mod(cell.faces)
        val until = floor(slot + 0.5f).toInt()
        val down = until - (until - digit).mod(cell.faces)
        return when {
            way > 0 -> up
            way < 0 -> down
            else -> if (up - slot <= slot - down) up else down
        }
    }
}

/** Rolls count in hundredths of a slot, because by default a spring stops within 0.01 of its target. */
private const val SLOT = 100f
private const val FAR = 1_000
private const val ALMOST = 0.05f
