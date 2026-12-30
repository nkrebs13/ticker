package io.github.nkrebs13.ticker

import androidx.compose.animation.core.spring
import androidx.compose.ui.geometry.Rect
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ColumnTest {
    private var now = 0L

    @Test
    fun rolls_the_way_it_is_told() {
        assertEquals(10f, roll(from = 9, to = 0, way = 1))
        assertEquals(0f, roll(from = 9, to = 0, way = -1))
        assertEquals(10f, roll(from = 9, to = 0, way = 0))
        assertEquals(-1f, roll(from = 0, to = 9, way = 0))
        assertEquals(5f, roll(from = 3, to = 5, way = 0))
    }

    @Test
    fun an_interruption_keeps_position_and_speed() {
        val column = column(1)
        column.moveTo(5, way = 1)
        repeat(6) { column.nextFrame() }
        val before = column.slot
        val speed = column.nextFrame()

        column.moveTo(7, way = 1)
        val speedAfter = column.nextFrame()

        assertTrue(before > 1f && before < 5f, "still rolling, at $before")
        assertTrue(abs(speedAfter - speed) < speed * 0.35f, "from $speed to $speedAfter slots per frame")
    }

    @Test
    fun a_stream_of_changes_never_falls_more_than_a_turn_behind() {
        val column = column(0)
        var digit = 0
        repeat(200) {
            digit = (digit + 9) % 10
            column.moveTo(digit, way = 1)
            val before = column.slot
            column.nextFrame()
            assertTrue(column.slot >= before, "rolled back at step $it")
            assertTrue(column.slot - before < 2f, "jumped at step $it")
        }
        repeat(200) { column.nextFrame() }
        assertEquals(digit, column.slot.toInt().mod(10))
    }

    @Test
    fun new_and_leaving_columns_roll_past_an_empty_slot() {
        val column = column(4)
        column.enterFrom(0f, Move(spring(), way = 1, nowNanos = now))
        assertEquals(3f, column.slot)
        assertNull(column.textAt(3))
        assertEquals("4", column.textAt(4)?.text)

        repeat(200) { column.nextFrame() }
        column.leaveTo(0f, Move(spring(), way = 1, nowNanos = now))
        repeat(200) { column.nextFrame() }
        assertEquals(5f, column.slot)
        assertNull(column.textAt(5))
        assertEquals(0f, column.alpha.value)
    }

    @Test
    fun a_new_column_can_turn_around() {
        val column = column(5)
        column.enterFrom(0f, Move(spring(), way = 1, nowNanos = now))
        repeat(3) { column.nextFrame() }
        column.moveTo(4, way = -1)
        repeat(200) { column.nextFrame() }
        assertEquals("4", column.textAt(column.slot.toInt())?.text)
    }

    @Test
    fun a_rolling_column_leaves_from_where_it_is() {
        for (way in listOf(1, -1)) {
            val column = column(1)
            column.moveTo(9, way = 1)
            repeat(5) { column.nextFrame() }
            val before = column.slot
            column.leaveTo(0f, Move(spring(), way, now))
            assertNotNull(column.textAt(before.toInt()), "still in view when leaving $way")
            assertNotNull(column.textAt(before.toInt() + 1), "still in view when leaving $way")
            repeat(200) { column.nextFrame() }
            assertNull(column.textAt(column.slot.roundToInt()))
            assertTrue(abs(column.slot - before) < 3f, "rolled from $before to ${column.slot}")
        }
    }

    @Test
    fun never_wears_out() {
        val column = column(0)
        for (turn in 1..5_000) {
            column.moveTo(turn * 9 % 10, way = 1)
            repeat(60) { column.nextFrame() }
        }
        assertTrue(column.slot < 2_000f, "at ${column.slot}")
        assertEquals("0", column.textAt(column.slot.roundToInt())?.text)
    }

    private fun roll(from: Int, to: Int, way: Int): Float {
        val column = column(from)
        column.moveTo(to, way)
        repeat(200) { column.nextFrame() }
        return column.slot
    }

    private fun column(digit: Int) = Column(cellsOf("$digit").single(), Rect.Zero)

    private fun Column.moveTo(digit: Int, way: Int) =
        moveTo(cellsOf("$digit").single(), Rect.Zero, Move(spring(stiffness = 300f), way, now))

    /** Returns how far the column rolled. */
    private fun Column.nextFrame(): Float {
        val before = slot
        now += 16_666_667
        advanceTo(now, durationScale = 1f)
        return slot - before
    }
}
