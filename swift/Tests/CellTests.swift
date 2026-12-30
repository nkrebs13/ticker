import SwiftUI
import Testing
@testable import Ticker

@Suite struct CellTests {
    @Test func digitsAndSymbolsStandAloneAndWordsStayWhole() {
        #expect(Cell.parse("-$12 USD").map(\.text) == ["-", "$", "1", "2", " ", "USD"])
        #expect(Cell.parse("👩🏽‍🚀 é5").map(\.text) == ["👩🏽‍🚀", " ", "é", "5"])
    }

    @Test func directionMarksAreLeftOut() {
        let cells = Cell.parse("\u{200F}-\u{200E}€5")
        #expect(cells.map(\.text) == ["-", "€", "5"])
        #expect(cells.map(\.start) == [1, 3, 4])
    }

    @Test func digitsKeepTheirNumeralSystem() {
        #expect(Cell.parse("٣")[0].digit == 3)
        #expect(Cell.parse("٣")[0].face(14) == "٤")
        #expect(Cell.parse("3")[0].face(-1) == "9")
    }

    @Test func smallCentsWithoutAPointAreTheirOwnNumber() {
        func price(_ dollars: String, _ cents: String) -> [Cell] {
            var cents = AttributedString(cents)
            cents.font = .caption
            return Cell.parse(AttributedString(dollars) + cents)
        }
        let old = price("$999", "95")
        let origins = Difference(from: old, to: price("$1,000", "05")).origins
        #expect(origins.map { $0.map { old[$0].text } ?? "_" }.joined() == "$__99995")
    }

    @Test func aHighlightedDigitBelongsToItsNumber() {
        var highlighted = AttributedString("$1,238")
        highlighted[highlighted.index(beforeCharacter: highlighted.endIndex)...].foregroundColor = .red
        let difference = Difference(from: Cell.parse(AttributedString("$1,239")), to: Cell.parse(highlighted))
        #expect(difference.origins == [0, 1, 2, 3, 4, 5])
        #expect(difference.trend == -1)
    }

    @Test func clocksCountToSixty() {
        #expect(Cell.parse("1:59:59").filter { $0.digit != nil }.map(\.faces) == [10, 6, 10, 6, 10])
        #expect(Cell.parse("59:59").filter { $0.digit != nil }.map(\.faces) == [6, 10, 6, 10])
        #expect(Cell.parse("1:75").filter { $0.digit != nil }.map(\.faces) == [10, 10, 10])
        #expect(Cell.parse("59").map(\.faces) == [10, 10])
    }

    /// `expected` lists, for each cell of the new text, the old cell it continues, or `_`.
    @Test(arguments: [
        ("$999.99", "$1,000.00", "$ _ _ 9 9 9 . 9 9"),
        ("$1,000.00", "$999.99", "$ 0 0 0 . 0 0"),
        ("1.5", "1.25", "1 . 5 _"),
        ("9.5", "10", "_ 9"),
        ("1,234.5", "234.5", "2 3 4 . 5"),
        ("12,34,567", "1,00,00,000", "_ _ 1 2 , 3 4 , 5 6 7"),
        ("999,99 €", "1.000,00 €", "_ _ 9 9 9 , 9 9   €"),
        ("1 234", "999", "2 3 4"),
        ("1'234.5", "999.5", "2 3 4 . 5"),
        ("٩٩٩٫٩", "١٬٠٠٠٫٠", "_ _ ٩ ٩ ٩ ٫ ٩"),
        ("1.234", "1.23", "1 . 2 3"),
        ("1.23", "1.234", "1 . 2 3 _"),
        ("999", "1.234", "_ _ 9 9 9"),
        ("1:00:00", "59:59", "0 0 : 0 0"),
        ("9:59", "10:00", "_ 9 : 5 9"),
        ("Time 59:59", "Time 1:00:00", "Time   _ _ 5 9 : 5 9"),
        ("Sold 5", "Sold 5 of 10", "Sold   _ _ _ _ _ 5"),
        ("31.12.2026", "1.1.2027", "1 . 2 . 2 0 2 6"),
        ("9K", "1M", "9 _"),
        ("-$5", "$5", "$ 5"),
        ("up", "down", "_"),
        ("", "5", "_"),
        ("5", "", ""),
    ])
    func columnsFollowPlaceValue(old: String, new: String, expected: String) {
        let cells = Cell.parse(old)
        let origins = Difference(from: cells, to: Cell.parse(new)).origins
        #expect(origins.map { $0.map { cells[$0].text } ?? "_" }.joined(separator: " ") == expected)
    }

    @Test(arguments: [
        (1, "$999.99", "$1,000.00"), (-1, "1.5", "1.25"), (1, "999,5 €", "1.000,0 €"), (1, "0.999", "1.5"),
        (1, "9:59", "10:00"), (-1, "1:00:00", "59:59"),
        // Negative numbers.
        (-1, "$5", "-$5"), (-1, "-$5", "-$6"), (1, "−5", "−4"), (0, "0", "-0"), (1, "-1:00:00", "-59:59"),
        (-1, "-1:58", "-1:59"), (-1, "-R$ 5,00", "-R$ 6,00"), (1, "-R$ 5,00", "R$ 3,00"), (-1, "-US$5.00", "-US$6.00"),
        (-1, "-CHF 5", "-CHF 6"), (-1, "CHF-5.00", "CHF-6.00"), (-1, "(-1.25%)", "(-1.50%)"), (-1, "($5.00)", "($6.00)"),
        // Not negative: a dash, ranges, dates, countdowns and counts.
        (1, "- 5", "- 6"), (1, "3-5", "3-6"), (1, "Dec-29", "Dec-30"), (-1, "T-1:00:00", "T-59:59"),
        (-1, "T-59:59", "T-59:58"), (1, "Inbox (5)", "Inbox (6)"), (1, "(5)", "(6)"),
        // Nothing to compare.
        (0, "up", "down"), (0, "", "5"), (0, "5 kg", "5 lb"),
    ])
    func trendFollowsTheNumber(expected: Int, old: String, new: String) {
        #expect(Difference(from: Cell.parse(old), to: Cell.parse(new)).trend == expected)
    }
}
