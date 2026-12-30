package io.github.nkrebs13.ticker

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle

/**
 * The smallest piece of text that animates on its own: one digit, one symbol, or one word.
 *
 * @property digit the digit, or -1.
 * @property faces how many digits the reel has: 10, or 6 for the tens of minutes and seconds.
 * @property styles what sets the cell apart from the rest of the text.
 */
internal class Cell(
    val text: String,
    val start: Int,
    val digit: Int = -1,
    val faces: Int = 10,
    val styles: List<AnnotatedString.Range<SpanStyle>> = emptyList(),
) {
    val end: Int get() = start + text.length
    val isDigit: Boolean get() = digit >= 0

    /** What makes the cell larger, smaller or raised. */
    val sizes: List<Any> get() = styles.map { it.item.fontSize to it.item.baselineShift }.filter { it != PLAIN }

    /** The `0` of this digit's numeral system, so `٣` rolls through `٠١٢٣٤٥٦٧٨٩`. */
    val zero: Char get() = text[0] - digit
}

/**
 * How one text turns into the next.
 *
 * @property from for each cell of the new text, the index of the old cell it continues, or -1 if it is new.
 * @property trend 1 if the numbers went up, -1 if they went down, 0 if there is nothing to compare.
 */
internal class Diff(val from: IntArray, val trend: Int)

internal fun diff(old: List<Cell>, new: List<Cell>): Diff {
    val oldText = Parsed(old)
    val newText = Parsed(new)
    val decimalHint = oldText.decimalMark() ?: newText.decimalMark()
    val oldKeys = oldText.keys(decimalHint)
    val newKeys = newText.keys(decimalHint)

    val indexByKey = HashMap<Key, Int>(oldKeys.size)
    oldKeys.forEachIndexed { index, key -> indexByKey[key] = index }
    return Diff(
        from = IntArray(newKeys.size) { indexByKey[newKeys[it]] ?: -1 },
        trend = trend(oldText.numbers, newText.numbers, decimalHint),
    )
}

internal fun cellsOf(annotated: AnnotatedString): List<Cell> = cellsOf(annotated.text).map { cell ->
    val styles = annotated.spanStyles.filter { it.start < cell.end && it.end > cell.start }
    if (styles.isEmpty()) return@map cell
    // They apply to the whole cell, whatever it shows.
    val whole = styles.map { AnnotatedString.Range(it.item, 0, cell.text.length) }
    Cell(cell.text, cell.start, cell.digit, cell.faces, whole)
}

internal fun cellsOf(text: String): List<Cell> = buildList {
    var start = 0
    while (start < text.length) {
        val char = text[start]
        if (char.isDigit()) {
            val digit = char.digitToInt()
            add(Cell(char.toString(), start, digit, faces = if (digit < 6 && isClockTens(text, start)) 6 else 10))
            start++
        } else if (char.category == CharCategory.FORMAT) {
            // Invisible, such as the direction marks that currencies have in Arabic and Hebrew.
            start++
        } else {
            val end = symbolEnd(text, start)
            add(Cell(text.substring(start, end), start))
            start = end
        }
    }
}

/** Whether the digit at [index] is the first of two next to a colon, as in `1:59`. */
private fun isClockTens(text: String, index: Int): Boolean {
    fun isDigit(at: Int) = text.getOrNull(at)?.isDigit() == true
    val isPair = !isDigit(index - 1) && isDigit(index + 1) && !isDigit(index + 2)
    return isPair && (text.getOrNull(index - 1) == ':' || text.getOrNull(index + 2) == ':')
}

/** Words stay whole so that ligatures and cursive scripts keep their shape; other symbols stand alone. */
private fun symbolEnd(text: String, start: Int): Int {
    var end = start + 1
    val isWord = text[start].isLetter()
    while (end < text.length) {
        val char = text[end]
        val joins =
            char.isLowSurrogate() ||
                (text[end - 1].isLowSurrogate() && char.isHighSurrogate()) ||
                char.category in COMBINING ||
                char == ZERO_WIDTH_JOINER ||
                text[end - 1] == ZERO_WIDTH_JOINER ||
                (isWord && char.isLetter())
        if (!joins) break
        end++
    }
    return end
}

/**
 * What a cell stands for, independent of where it sits. Cells with equal keys are the same column.
 *
 * [group] counts the numbers to the right of the cell, so `1:59:59` and `59:59` share their minutes and seconds. What
 * comes before the first number is a label of its own.
 * Digits are identified by [place] (0 for ones, 1 for tens, -1 for tenths) and the reel they are on, symbols by
 * [text] and how many came before.
 */
private data class Key(val group: Int, val place: Int, val text: String, val variant: Int)

/** A number inside the text: its cells, and the mark that might be its decimal point. */
private class Number(val cells: List<Cell>, val isNegative: Boolean) {
    private val marks = cells.filterNot { it.isDigit }.map { it.text[0] }
    private val lastMark = marks.lastOrNull()
    private val digitsAfterLastMark = cells.size - 1 - cells.indexOfLast { !it.isDigit }

    /** The decimal mark, or null when the number has none or it can't be told apart from a grouping mark. */
    val certainDecimalMark: Char? =
        lastMark.takeIf {
            when {
                it == null || it in GROUPING_ONLY || marks.count { mark -> mark == it } > 1 -> false
                it == ARABIC_DECIMAL -> true
                marks.size > 1 || digitsAfterLastMark != 3 -> true
                else -> cells.size > 7 || cells[0].digit == 0
            }
        }

    fun decimalMark(hint: Char?): Char? =
        certainDecimalMark ?: lastMark.takeIf { it != null && it == hint && marks.size == 1 }

    /** Place of the first digit. */
    fun highestPlace(hint: Char?): Int = cells.count { it.isDigit } - fractionDigits(hint) - 1

    private fun fractionDigits(hint: Char?) = if (decimalMark(hint) == null) 0 else digitsAfterLastMark

    fun digitAt(place: Int, hint: Char?): Int {
        val index = highestPlace(hint) - place
        if (index < 0) return 0
        var seen = 0
        for (cell in cells) if (cell.isDigit && seen++ == index) return cell.digit
        return 0
    }

    fun lowestPlace(hint: Char?): Int = -fractionDigits(hint)
}

private class Parsed(private val cells: List<Cell>) {
    /** A [Number], or the list of symbol cells between two numbers. */
    private val segments = mutableListOf<Any>()
    val numbers: List<Number>

    init {
        var index = 0
        while (index < cells.size) {
            val end = if (cells[index].isDigit) numberEnd(index) else symbolsEnd(index)
            val part = cells.subList(index, end)
            segments += if (cells[index].isDigit) Number(part, isNegative(index)) else part
            index = end
        }
        numbers = segments.filterIsInstance<Number>()
    }

    fun decimalMark(): Char? = numbers.firstNotNullOfOrNull { it.certainDecimalMark }

    fun keys(decimalHint: Char?): List<Key> = buildList(cells.size) {
        var group = LABEL
        var numbersLeft = numbers.size
        val occurrences = HashMap<String, Int>()
        for (segment in segments) {
            if (segment is Number) {
                group = --numbersLeft
                occurrences.clear()
                addNumber(segment, group, decimalHint)
            } else {
                for (cell in segment as List<*>) {
                    val text = (cell as Cell).text
                    val occurrence = occurrences[text] ?: 0
                    occurrences[text] = occurrence + 1
                    add(Key(group, SYMBOL, text, occurrence))
                }
            }
        }
    }

    private fun MutableList<Key>.addNumber(number: Number, group: Int, decimalHint: Char?) {
        var place = number.highestPlace(decimalHint)
        for (cell in number.cells) {
            if (cell.isDigit) {
                add(Key(group, place, cell.zero.toString(), cell.faces))
                place--
            } else {
                // A mark belongs to the digit on its left, so grouping marks keep their thousands.
                add(Key(group, place + 1, cell.text, 0))
            }
        }
    }

    private fun symbolsEnd(start: Int): Int {
        var end = start
        while (end < cells.size && !cells[end].isDigit) end++
        return end
    }

    private fun numberEnd(start: Int): Int {
        var end = start + 1
        while (end < cells.size && (cells[end].isDigit || isMark(end))) {
            // Small cents without a point are a number of their own. Digits in another color are not.
            if (cells[end].isDigit && cells[end - 1].isDigit && cells[end].sizes != cells[end - 1].sizes) break
            end++
        }
        // "31.12.2026" and "1.2.3" are several numbers, not one with groups.
        val part = cells.subList(start, end)
        val marks = part.filterNot { it.isDigit }
        val isGrouped = marks.size < 2 || marks[0].text != marks[1].text || hasGroups(part)
        return if (isGrouped) end else start + part.indexOf(marks[0])
    }

    /** Whether the digits between the marks come in threes, or in twos before the last three, as in India. */
    private fun hasGroups(part: List<Cell>): Boolean {
        val lengths = part.joinToString("") { if (it.isDigit) "0" else it.text }.split(part.first { !it.isDigit }.text)
        val thousands = lengths.last().takeWhile { it == '0' }.length
        return thousands == 3 && lengths.drop(1).dropLast(1).let { inner ->
            inner.all { it.length == 3 } || inner.all { it.length == 2 }
        }
    }

    /** Whether the cell at [index], which follows a digit, is a decimal or grouping mark. */
    private fun isMark(index: Int): Boolean {
        val mark = cells[index].text.singleOrNull() ?: return false
        if (mark in MARKS) return cells.getOrNull(index + 1)?.isDigit == true
        if (mark !in SPACES) return false
        return (1..3).all { cells.getOrNull(index + it)?.isDigit == true } &&
            cells.getOrNull(index + 4)?.isDigit != true
    }

    private fun isNegative(start: Int): Boolean {
        // Minutes and seconds have the sign of the hours: "-1:59:59".
        if (cells.getOrNull(start - 1)?.text == ":" && cells.getOrNull(start - 2)?.isDigit == true) {
            return (segments[segments.size - 2] as Number).isNegative
        }
        // Accounting: "($5.00)". Without a currency it is more likely a count, as in "(5)".
        if (cells[0].text == "(" && cells.last().text == ")") {
            if (cells.any { it.text[0].category == CharCategory.CURRENCY_SYMBOL }) return true
        }
        // A currency may stand between the minus and the number: "-$5", "-R$ 5", "-CHF 5".
        var index = start - 1
        while (index >= 0 && !cells[index].isDigit && cells[index].text[0] !in MINUSES) index--
        if (index < 0 || cells[index].isDigit) return false
        val currency = cells.subList(index + 1, start)
        val isSign = currency.size <= 3 && currency.firstOrNull()?.isSpace != true && currency.count { it.isSpace } <= 1
        // After a word or a digit it is a hyphen: "Dec-29", "3-5". After a currency code it isn't: "CHF-5".
        val before = cells.getOrNull(index - 1)?.text.orEmpty()
        val isCode = before.length == 3 && before.all { it.isUpperCase() }
        return isSign && (isCode || before.lastOrNull()?.isLetterOrDigit() != true)
    }

    private val Cell.isSpace: Boolean get() = text[0].isWhitespace()
}

private fun trend(old: List<Number>, new: List<Number>, hint: Char?): Int {
    if (old.isEmpty() || new.isEmpty()) return 0
    // "59:59" to "1:00:00" is up, "-59:59" to "-1:00:00" is down.
    if (old.size !=
        new.size
    ) {
        return new.size.compareTo(old.size) * if (old[0].isNegative && new[0].isNegative) -1 else 1
    }
    for (index in old.indices) {
        val order = compare(new[index], old[index], hint)
        if (order != 0) return order
    }
    return 0
}

private fun compare(a: Number, b: Number, hint: Char?): Int {
    val high = maxOf(a.highestPlace(hint), b.highestPlace(hint))
    val low = minOf(a.lowestPlace(hint), b.lowestPlace(hint))
    var magnitude = 0
    var isZero = true
    for (place in high downTo low) {
        val digitA = a.digitAt(place, hint)
        val digitB = b.digitAt(place, hint)
        if (digitA != 0 || digitB != 0) isZero = false
        magnitude = digitA.compareTo(digitB)
        if (magnitude != 0) break
    }
    return when {
        isZero -> 0
        a.isNegative != b.isNegative -> if (a.isNegative) -1 else 1
        a.isNegative -> -magnitude
        else -> magnitude
    }
}

private val PLAIN = SpanStyle().let { it.fontSize to it.baselineShift }
private const val SYMBOL = Int.MAX_VALUE
private const val LABEL = -1
private const val ZERO_WIDTH_JOINER = '\u200D'
private const val ARABIC_DECIMAL = '\u066B'
private const val MARKS = ".,'\u2019_\u066B\u066C"
private const val SPACES = " \u00A0\u2009\u202F"
private const val GROUPING_ONLY = "'\u2019_\u066C$SPACES"
private const val MINUSES = "-\u2212"
private val COMBINING =
    setOf(
        CharCategory.NON_SPACING_MARK,
        CharCategory.COMBINING_SPACING_MARK,
        CharCategory.ENCLOSING_MARK,
    )
