package io.github.nkrebs13.ticker

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.sp
import kotlin.test.Test
import kotlin.test.assertEquals

class CellsTest {
    @Test
    fun digits_and_symbols_stand_alone_and_words_stay_whole() {
        assertEquals(listOf("-", "$", "1", "2", " ", "USD"), cellsOf("-$12 USD").map { it.text })
    }

    @Test
    fun characters_made_of_several_code_points_stay_whole() {
        assertEquals(listOf("👩🏽‍🚀", " ", "é", "5"), cellsOf("👩🏽‍🚀 é5").map { it.text })
    }

    @Test
    fun direction_marks_are_left_out() {
        val cells = cellsOf("\u200F-\u200E\u20AC5")
        assertEquals(listOf("-", "€", "5"), cells.map { it.text })
        assertEquals(listOf(1, 3, 4), cells.map { it.start })
        assertTrend(-1, "\u200F-\u200E€5", "\u200F-\u200E€6")
    }

    @Test
    fun digits_keep_their_numeral_system() {
        val cell = cellsOf("٣").single()
        assertEquals(3, cell.digit)
        assertEquals('٠', cell.zero)
    }

    @Test
    fun clocks_count_to_sixty() {
        assertEquals(listOf(10, 6, 10, 6, 10), cellsOf("1:59:59").filter { it.isDigit }.map { it.faces })
        assertEquals(listOf(6, 10, 6, 10), cellsOf("59:59").filter { it.isDigit }.map { it.faces })
        assertEquals(listOf(10, 10, 10), cellsOf("1:75").filter { it.isDigit }.map { it.faces })
        assertEquals(listOf(10, 10), cellsOf("59").map { it.faces })
    }

    @Test
    fun columns_follow_place_value() {
        assertColumns("$999.99", "$1,000.00", "$ _ _ 9 9 9 . 9 9")
        assertColumns("$1,000.00", "$999.99", "$ 0 0 0 . 0 0")
        assertColumns("1.5", "1.25", "1 . 5 _")
        assertColumns("9.5", "10", "_ 9")
        assertColumns("1,234.5", "234.5", "2 3 4 . 5")
        assertColumns("12,34,567", "1,00,00,000", "_ _ 1 2 , 3 4 , 5 6 7")
    }

    @Test
    fun columns_follow_place_value_in_every_locale() {
        assertColumns("999,99 €", "1.000,00 €", "_ _ 9 9 9 , 9 9   €")
        assertColumns("1 234", "999", "2 3 4")
        assertColumns("1'234.5", "999.5", "2 3 4 . 5")
        assertColumns("٩٩٩٫٩", "١٬٠٠٠٫٠", "_ _ ٩ ٩ ٩ ٫ ٩")
    }

    @Test
    fun a_mark_that_could_mean_either_is_settled_by_the_other_text() {
        assertColumns("1.234", "1.23", "1 . 2 3")
        assertColumns("1.23", "1.234", "1 . 2 3 _")
        assertColumns("999", "1.234", "_ _ 9 9 9")
    }

    @Test
    fun several_numbers_line_up_from_the_right() {
        assertColumns("1:00:00", "59:59", "0 0 : 0 0")
        assertColumns("9:59", "10:00", "_ 9 : 5 9")
    }

    @Test
    fun a_label_stays_when_the_numbers_after_it_change() {
        assertColumns("Time 59:59", "Time 1:00:00", "Time   _ _ 5 9 : 5 9")
        assertColumns("Sold 5", "Sold 5 of 10", "Sold   _ _ _ _ _ 5")
    }

    @Test
    fun small_cents_without_a_point_are_their_own_number() {
        fun price(dollars: String, cents: String) = cellsOf(
            buildAnnotatedString {
                append(dollars)
                withStyle(SpanStyle(fontSize = 10.sp)) { append(cents) }
            },
        )
        val old = price("$999", "95")
        val from = diff(old, price("$1,000", "05")).from
        assertEquals("$ _ _ 9 9 9 9 5", from.joinToString(" ") { if (it < 0) "_" else old[it].text })
    }

    @Test
    fun a_highlighted_digit_belongs_to_its_number() {
        val highlighted = buildAnnotatedString {
            append("$1,23")
            withStyle(SpanStyle(color = Color.Red)) { append("8") }
        }
        val diff = diff(cellsOf("$1,239"), cellsOf(highlighted))
        assertEquals(listOf(0, 1, 2, 3, 4, 5), diff.from.toList())
        assertEquals(-1, diff.trend)
    }

    @Test
    fun dates_are_several_numbers() {
        assertColumns("31.12.2026", "1.1.2027", "1 . 2 . 2 0 2 6")
    }

    @Test
    fun changed_symbols_are_new_columns() {
        assertColumns("9K", "1M", "9 _")
        assertColumns("-$5", "$5", "$ 5")
        assertColumns("up", "down", "_")
    }

    @Test
    fun empty_text() {
        assertColumns("", "5", "_")
        assertColumns("5", "", "")
    }

    @Test
    fun trend_follows_the_number() {
        assertTrend(1, "$999.99", "$1,000.00")
        assertTrend(-1, "1.5", "1.25")
        assertTrend(1, "999,5 €", "1.000,0 €")
        assertTrend(1, "0.999", "1.5")
        assertTrend(1, "9:59", "10:00")
        assertTrend(-1, "1:00:00", "59:59")
    }

    @Test
    fun trend_of_negative_numbers() {
        assertTrend(-1, "$5", "-$5")
        assertTrend(-1, "-$5", "-$6")
        assertTrend(1, "−5", "−4")
        assertTrend(0, "0", "-0")
        assertTrend(1, "-1:00:00", "-59:59")
        assertTrend(-1, "-1:58", "-1:59")
    }

    @Test
    fun trend_of_negative_money() {
        for (format in listOf("-R$ %", "-US$%", "-CHF %", "-kr %", "CHF-%", "(-%%)", "- %", "($%)")) {
            val expected = if (format == "- %") 1 else -1 // A dash, not a minus.
            assertTrend(expected, format.replaceFirst("%", "5.00"), format.replaceFirst("%", "6.00"))
        }
        assertTrend(1, "-R$ 5,00", "R$ 3,00")
        assertTrend(-1, "$5", "($6)")
    }

    @Test
    fun a_hyphen_is_not_a_minus_and_a_count_is_not_a_loss() {
        assertTrend(1, "3-5", "3-6")
        assertTrend(1, "Dec-29", "Dec-30")
        assertTrend(-1, "T-1:00:00", "T-59:59")
        assertTrend(-1, "T-59:59", "T-59:58")
        assertTrend(1, "Inbox (5)", "Inbox (6)")
        assertTrend(1, "(5)", "(6)")
    }

    @Test
    fun trend_without_numbers() {
        assertTrend(0, "up", "down")
        assertTrend(0, "", "5")
        assertTrend(0, "5 kg", "5 lb")
    }

    /** [expected] lists, for each cell of [new], the old cell it continues, or `_`. */
    private fun assertColumns(old: String, new: String, expected: String) {
        val oldCells = cellsOf(old)
        val from = diff(oldCells, cellsOf(new)).from
        assertEquals(expected, from.joinToString(" ") { if (it < 0) "_" else oldCells[it].text }, "$old -> $new")
    }

    private fun assertTrend(expected: Int, old: String, new: String) =
        assertEquals(expected, diff(cellsOf(old), cellsOf(new)).trend, "$old -> $new")
}
