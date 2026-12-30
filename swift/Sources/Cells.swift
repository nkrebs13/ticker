import SwiftUI

/// The smallest piece of text that animates on its own: one digit, one symbol, or one word.
struct Cell: Equatable {
    var text: String
    /// Where the cell starts, in UTF-16 code units.
    var start: Int
    var digit: Int?
    /// How many digits the reel has: 10, or 6 for the tens of minutes and seconds.
    var faces = 10
    /// What sets the cell apart from the rest of the text.
    var attributes = AttributeContainer()

    var end: Int { start + text.utf16.count }

    /// Another digit in this one's numeral system, so `٣` rolls through `٠١٢٣٤٥٦٧٨٩`.
    func face(_ slot: Int) -> String {
        guard let digit, let scalar = text.unicodeScalars.first else { return text }
        let face = slot.modulo(faces)
        return UnicodeScalar(scalar.value - UInt32(digit) + UInt32(face)).map { String($0) } ?? text
    }

    func hasSize(of other: Cell) -> Bool {
        attributes.swiftUI.font == other.attributes.swiftUI.font
            && attributes.swiftUI.baselineOffset == other.attributes.swiftUI.baselineOffset
    }

    static func parse(_ text: AttributedString) -> [Cell] {
        var cells = parse(String(text.characters))
        guard text.runs.count > 1 || text.runs.first?.attributes != AttributeContainer() else { return cells }
        let styles = text.runs.flatMap { run in
            Array(repeating: run.attributes, count: String(text[run.range].characters).utf16.count)
        }
        for index in cells.indices { cells[index].attributes = styles[cells[index].start] }
        return cells
    }

    static func parse(_ text: String) -> [Cell] {
        let characters = Array(text)
        var cells: [Cell] = []
        var index = 0
        var start = 0
        while index < characters.count {
            if characters[index].isInvisible {
                start += characters[index].utf16.count
                index += 1
                continue
            }
            var cell: Cell
            if let digit = characters[index].decimalDigit {
                let isTens = digit < 6 && isClockTens(characters, index)
                cell = Cell(text: String(characters[index]), start: start, digit: digit, faces: isTens ? 6 : 10)
                index += 1
            } else {
                // Words stay whole so that ligatures and cursive scripts keep their shape.
                let first = index
                index += 1
                if characters[first].isLetter {
                    while index < characters.count, characters[index].isLetter { index += 1 }
                }
                cell = Cell(text: String(characters[first..<index]), start: start)
            }
            cells.append(cell)
            start = cell.end
        }
        return cells
    }

    /// Whether the digit at `index` is the first of two next to a colon, as in `1:59`.
    private static func isClockTens(_ characters: [Character], _ index: Int) -> Bool {
        func character(_ at: Int) -> Character? { characters.indices.contains(at) ? characters[at] : nil }
        func isDigit(_ at: Int) -> Bool { character(at)?.decimalDigit != nil }
        let isPair = !isDigit(index - 1) && isDigit(index + 1) && !isDigit(index + 2)
        return isPair && (character(index - 1) == ":" || character(index + 2) == ":")
    }
}

/// How one text turns into the next.
struct Difference {
    /// For each cell of the new text, the index of the old cell it continues, or nil if it is new.
    let origins: [Int?]
    /// 1 if the numbers went up, -1 if they went down, 0 if there is nothing to compare.
    let trend: Int

    init(from old: [Cell], to new: [Cell]) {
        let oldText = Parsed(old)
        let newText = Parsed(new)
        let hint = oldText.decimalMark ?? newText.decimalMark
        let indices = Dictionary(
            oldText.keys(decimalHint: hint).enumerated().map { ($1, $0) }, uniquingKeysWith: { first, _ in first }
        )
        origins = newText.keys(decimalHint: hint).map { indices[$0] }
        trend = Self.trend(oldText.numbers, newText.numbers, hint)
    }

    private static func trend(_ old: [Number], _ new: [Number], _ hint: Character?) -> Int {
        guard let first = old.first, let newFirst = new.first else { return 0 }
        if old.count != new.count {
            // "59:59" to "1:00:00" is up, "-59:59" to "-1:00:00" is down.
            let isUp = (new.count > old.count) != (first.isNegative && newFirst.isNegative)
            return isUp ? 1 : -1
        }
        for (a, b) in zip(new, old) {
            let order = a.compare(b, hint)
            if order != 0 { return order }
        }
        return 0
    }
}

/// What a cell stands for, independent of where it sits. Cells with equal keys are the same column.
///
/// `group` counts the numbers to the right of the cell, so `1:59:59` and `59:59` share their minutes and seconds. What
/// comes before the first number is a label of its own. Digits are identified by `place` (0 for ones, 1 for tens, -1 for
/// tenths) and the reel they are on, symbols by `text` and how many came before.
private struct Key: Hashable {
    let group: Int
    let place: Int
    let text: String
    let variant: Int
}

/// A number inside the text: its cells, and the mark that might be its decimal point.
private struct Number {
    let cells: [Cell]
    let isNegative: Bool

    private var marks: [Character] { cells.filter { $0.digit == nil }.compactMap(\.text.first) }
    private var digitsAfterLastMark: Int {
        cells.lastIndex { $0.digit == nil }.map { cells.count - 1 - $0 } ?? 0
    }

    /// The decimal mark, or nil when the number has none or it can't be told apart from a grouping mark.
    var certainDecimalMark: Character? {
        let marks = marks
        guard let last = marks.last, !groupingOnly.contains(last), marks.filter({ $0 == last }).count == 1 else { return nil }
        let isCertain = last == "\u{066B}" || marks.count > 1 || digitsAfterLastMark != 3
            || cells.count > 7 || cells[0].digit == 0
        return isCertain ? last : nil
    }

    private func fractionDigits(_ hint: Character?) -> Int {
        let marks = marks
        let isDecimal = certainDecimalMark != nil || (marks.count == 1 && marks[0] == hint)
        return isDecimal ? digitsAfterLastMark : 0
    }

    /// The digits and the place of the last one.
    private func digits(_ hint: Character?) -> (values: [Int], lowest: Int) {
        (cells.compactMap(\.digit), -fractionDigits(hint))
    }

    func keys(group: Int, hint: Character?) -> [Key] {
        let (values, lowest) = digits(hint)
        var place = lowest + values.count - 1
        return cells.map { cell in
            guard cell.digit != nil else {
                // A mark belongs to the digit on its left, so grouping marks keep their thousands.
                return Key(group: group, place: place + 1, text: cell.text, variant: 0)
            }
            defer { place -= 1 }
            return Key(group: group, place: place, text: cell.face(0), variant: cell.faces)
        }
    }

    func compare(_ other: Number, _ hint: Character?) -> Int {
        let (a, lowA) = digits(hint)
        let (b, lowB) = other.digits(hint)
        func digit(_ digits: [Int], _ lowest: Int, _ place: Int) -> Int {
            let index = digits.count - 1 - (place - lowest)
            return digits.indices.contains(index) ? digits[index] : 0
        }
        var magnitude = 0
        var isZero = true
        for place in stride(from: max(lowA + a.count, lowB + b.count), through: min(lowA, lowB), by: -1) {
            let x = digit(a, lowA, place), y = digit(b, lowB, place)
            if x != 0 || y != 0 { isZero = false }
            if x != y { magnitude = x > y ? 1 : -1; break }
        }
        if isZero { return 0 }
        if isNegative != other.isNegative { return isNegative ? -1 : 1 }
        return isNegative ? -magnitude : magnitude
    }
}

private struct Parsed {
    private enum Segment { case number(Number), symbols([Cell]) }

    private let cells: [Cell]
    private var segments: [Segment] = []

    var numbers: [Number] { segments.compactMap { if case .number(let number) = $0 { number } else { nil } } }
    var decimalMark: Character? { numbers.lazy.compactMap(\.certainDecimalMark).first }

    init(_ cells: [Cell]) {
        self.cells = cells
        var index = 0
        while index < cells.count {
            let isNumber = cells[index].digit != nil
            let end = isNumber ? numberEnd(index) : symbolsEnd(index)
            let part = Array(cells[index..<end])
            segments.append(isNumber ? .number(Number(cells: part, isNegative: isNegative(index))) : .symbols(part))
            index = end
        }
    }

    func keys(decimalHint: Character?) -> [Key] {
        var group = -1
        var numbersLeft = numbers.count
        var seen: [String: Int] = [:]
        return segments.flatMap { segment -> [Key] in
            switch segment {
            case .number(let number):
                numbersLeft -= 1
                group = numbersLeft
                seen = [:]
                return number.keys(group: group, hint: decimalHint)
            case .symbols(let cells):
                return cells.map { cell in
                    defer { seen[cell.text, default: 0] += 1 }
                    return Key(group: group, place: .max, text: cell.text, variant: seen[cell.text, default: 0])
                }
            }
        }
    }

    private func isDigit(_ index: Int) -> Bool { cells.indices.contains(index) && cells[index].digit != nil }

    private func symbolsEnd(_ start: Int) -> Int {
        cells[start...].firstIndex { $0.digit != nil } ?? cells.count
    }

    private func numberEnd(_ start: Int) -> Int {
        var end = start + 1
        while end < cells.count, isDigit(end) || isMark(end) {
            // Small cents without a point are a number of their own. Digits in another color are not.
            if isDigit(end), isDigit(end - 1), !cells[end].hasSize(of: cells[end - 1]) { break }
            end += 1
        }
        // "31.12.2026" and "1.2.3" are several numbers, not one with groups.
        let marks = (start..<end).filter { !isDigit($0) }
        guard marks.count > 1, cells[marks[0]].text == cells[marks[1]].text, !hasGroups(start..<end, marks) else { return end }
        return marks[0]
    }

    /// Whether the digits between the marks come in threes, or in twos before the last three, as in India.
    private func hasGroups(_ range: Range<Int>, _ marks: [Int]) -> Bool {
        let first = cells[marks[0]].text
        let grouping = marks.filter { cells[$0].text == first }
        let end = marks.first { $0 > grouping.last! } ?? range.upperBound
        guard end - grouping.last! - 1 == 3 else { return false }
        let inner = zip(grouping, grouping.dropFirst()).map { $1 - $0 - 1 }
        return inner.allSatisfy { $0 == 3 } || inner.allSatisfy { $0 == 2 }
    }

    /// Whether the cell at `index`, which follows a digit, is a decimal or grouping mark.
    private func isMark(_ index: Int) -> Bool {
        guard let mark = cells[index].text.first else { return false }
        if marks.contains(mark) { return isDigit(index + 1) }
        return spaces.contains(mark) && (1...3).allSatisfy { isDigit(index + $0) } && !isDigit(index + 4)
    }

    private func isNegative(_ start: Int) -> Bool {
        // Minutes and seconds have the sign of the hours: "-1:59:59".
        if start > 1, cells[start - 1].text == ":", isDigit(start - 2), case .number(let hours)? = segments.dropLast().last {
            return hours.isNegative
        }
        // Accounting: "($5.00)". Without a currency it is more likely a count, as in "(5)".
        if cells.first?.text == "(", cells.last?.text == ")",
           cells.contains(where: { $0.text.first?.isCurrencySymbol == true }) {
            return true
        }
        // A currency may stand between the minus and the number: "-$5", "-R$ 5", "-CHF 5".
        var index = start - 1
        while index >= 0, !isDigit(index), !minuses.contains(cells[index].text) { index -= 1 }
        guard index >= 0, !isDigit(index) else { return false }
        let currency = cells[(index + 1)..<start].map { $0.text.first?.isWhitespace == true }
        let isSign = currency.count <= 3 && currency.first != true && currency.filter { $0 }.count <= 1
        // After a word or a digit it is a hyphen: "Dec-29", "3-5". After a currency code it isn't: "CHF-5".
        let before = index > 0 ? cells[index - 1].text : ""
        let isCode = before.count == 3 && before.allSatisfy(\.isUppercase)
        return isSign && (isCode || before.last.map { $0.isLetter || $0.isNumber } != true)
    }
}

private let spaces: Set<Character> = [" ", "\u{00A0}", "\u{2009}", "\u{202F}"]
private let marks: Set<Character> = [".", ",", "'", "\u{2019}", "_", "\u{066B}", "\u{066C}"]
private let groupingOnly: Set<Character> = spaces.union(["'", "\u{2019}", "_", "\u{066C}"])
private let minuses: Set<String> = ["-", "\u{2212}"]

private extension Character {
    /// Direction marks and the like, which currencies have in Arabic and Hebrew.
    var isInvisible: Bool { unicodeScalars.allSatisfy { $0.properties.generalCategory == .format } }

    var decimalDigit: Int? {
        guard unicodeScalars.count == 1, let scalar = unicodeScalars.first,
              scalar.properties.numericType == .decimal else { return nil }
        return wholeNumberValue
    }
}

extension Int {
    /// The remainder, which is never negative.
    func modulo(_ divisor: Int) -> Int { ((self % divisor) + divisor) % divisor }
}
