import SwiftUI

/// One place in the text and the reel behind it.
///
/// The reel is endless: digit `d` sits at every slot that ends in `d`, so rolling from 9 to 0 is one step, to slot 10.
struct Column: Identifiable {
    let id: Int
    var cell: Cell
    var left: Double
    var width: Double
    var slot: Int
    var line: Line
    /// Where the column came from. It counts for as much as the column has yet to enter.
    let start: Pose
    /// The slots that show something. Symbols have only one.
    var visible: ClosedRange<Int>
    var isLeaving = false

    /// What SwiftUI animates. A column it hasn't seen before starts at zero.
    var target: Lanes { [left, width, Double(slot), isLeaving ? 0 : 1, line.baseline, line.height, 1, 0] }

    /// Where the column is, given how far SwiftUI has come.
    func pose(_ lanes: Lanes) -> Pose {
        let rest = 1 - lanes[6]
        return Pose(
            left: lanes[0] + start.left * rest,
            width: lanes[1] + start.width * rest,
            slot: lanes[2] + start.slot * rest,
            alpha: lanes[3] + start.alpha * rest,
            // A bouncy animation overshoots, but no line is lower than nothing.
            line: Line(baseline: lanes[4] + start.line.baseline * rest, height: max(lanes[5] + start.line.height * rest, 1))
        )
    }

    var restingPose: Pose {
        Pose(left: left, width: width, slot: Double(slot), alpha: isLeaving ? 0 : 1, line: line)
    }

    func face(at slot: Int) -> Face? {
        visible.contains(slot) ? Face(text: cell.face(slot), attributes: cell.attributes) : nil
    }
}

/// What a reel shows in one slot.
struct Face: Hashable {
    let text: String
    let attributes: AttributeContainer
}

/// Left, width, slot, alpha, baseline, height, and how far the column has entered.
typealias Lanes = SIMD8<Double>

struct Pose: Equatable {
    var left: Double
    var width: Double
    var slot: Double
    var alpha: Double
    var line: Line
}

/// The vertical place of the text. It moves when text shrinks to fit.
struct Line: Equatable {
    var baseline: Double
    var height: Double
}

/// Where a cell is in the text.
struct Span: Equatable {
    var left: Double
    var width: Double
}

/// All columns of a ticker.
struct Columns {
    private(set) var all: [Column] = []
    private var nextID = 0

    private var current: [Column] { all.filter { !$0.isLeaving } }
    var cells: [Cell] { current.map(\.cell) }
    var targets: Values { Values(lanes: Dictionary(uniqueKeysWithValues: all.map { ($0.id, $0.target) })) }

    init() {}

    /// Columns at rest.
    init(_ cells: [Cell], at spans: [Span], line: Line) {
        all = zip(cells, spans).map { cell, span in
            let slot = cell.digit ?? 0
            let pose = Pose(left: span.left, width: span.width, slot: Double(slot), alpha: 1, line: line)
            return make(cell, span, slot: slot, line: line, start: pose, visible: Self.everything(cell))
        }
    }

    /// Moves the columns to where a new font or space puts them. Digits keep rolling.
    mutating func place(at spans: [Span], line: Line) {
        var index = 0
        for position in all.indices where !all[position].isLeaving {
            guard spans.indices.contains(index) else { return }
            all[position].left = spans[index].left
            all[position].width = spans[index].width
            all[position].line = line
            index += 1
        }
    }

    /// Sends every column to its place in a new text.
    ///
    /// - Parameters:
    ///   - way: 1 for up, -1 for down, 0 for whichever is closest.
    ///   - poses: where the columns are on screen right now. A column that isn't listed is where it should be.
    mutating func change(
        to cells: [Cell], at spans: [Span], line: Line, origins: [Int?], way: Int, poses: [Int: Pose]
    ) {
        let old = current
        let direction = way < 0 ? -1 : 1 // Symbols have no closest way, so they go up.
        func pose(_ column: Column) -> Pose { poses[column.id] ?? column.restingPose }

        // How far each old column moves, if it stays.
        var shifts = [Double?](repeating: nil, count: old.count)

        // What is new appears next to its left neighbor, wherever that is by now.
        var shift = 0.0
        var next: [Column] = []
        for (index, (cell, span)) in zip(cells, spans).enumerated() {
            if let origin = origins[index] {
                var column = old[origin]
                let now = pose(column)
                let right = span.left + span.width
                shift = now.left + now.width - right
                shifts[origin] = right - column.left - column.width
                if let digit = cell.digit, digit != column.cell.digit {
                    column.slot = Self.nextSlot(digit, faces: cell.faces, way: way, from: now.slot)
                    column.visible = min(column.visible.lowerBound, column.slot)...max(column.visible.upperBound, column.slot)
                }
                column.cell = cell
                column.left = span.left
                column.width = span.width
                column.line = line
                next.append(column)
            } else {
                let slot = cell.digit ?? 0
                let start = Pose(
                    left: span.left + shift, width: span.width, slot: Double(slot - direction), alpha: 0, line: line
                )
                let everything = Self.everything(cell)
                let visible = direction > 0 ? slot...everything.upperBound : everything.lowerBound...slot
                next.append(make(cell, span, slot: slot, line: line, start: start, visible: visible))
            }
        }

        // What is gone rolls on from what is in view to an empty slot, and follows its left neighbor while it fades.
        shift = 0
        for (index, var column) in old.enumerated() {
            if let moved = shifts[index] {
                shift = moved
                continue
            }
            let slot = pose(column).slot
            let exit = direction > 0 ? Int((slot - 0.05).rounded(.up)) + 1 : Int((slot + 0.05).rounded(.down)) - 1
            let range = column.visible
            column.visible = direction > 0
                ? min(range.lowerBound, exit - 1)...min(range.upperBound, exit - 1)
                : max(range.lowerBound, exit + 1)...max(range.upperBound, exit + 1)
            column.slot = exit
            column.left += shift
            column.isLeaving = true
            next.append(column)
        }
        all = next + all.filter { $0.isLeaving && (poses[$0.id]?.alpha ?? 0) > 0.01 }
    }

    private mutating func make(
        _ cell: Cell, _ span: Span, slot: Int, line: Line, start: Pose, visible: ClosedRange<Int>
    ) -> Column {
        defer { nextID += 1 }
        return Column(
            id: nextID, cell: cell, left: span.left, width: span.width, slot: slot, line: line, start: start, visible: visible
        )
    }

    private static func everything(_ cell: Cell) -> ClosedRange<Int> {
        cell.digit == nil ? 0...0 : -.max...(.max)
    }

    /// The closest slot with `digit` in the direction of `way`, from what is in view now.
    private static func nextSlot(_ digit: Int, faces: Int, way: Int, from slot: Double) -> Int {
        // Half a slot of tolerance: a digit almost in place, or just past it, doesn't go all the way around.
        let from = Int((slot - 0.5).rounded(.up))
        let up = from + (digit - from).modulo(faces)
        let until = Int((slot + 0.5).rounded(.down))
        let down = until - (until - digit).modulo(faces)
        if way == 0 { return Double(up) - slot <= slot - Double(down) ? up : down }
        return way > 0 ? up : down
    }
}

/// The lanes of every column. One that is missing counts as zero.
struct Values: VectorArithmetic {
    var lanes: [Int: Lanes] = [:]

    static let zero = Values()

    static func + (a: Values, b: Values) -> Values { Values(lanes: a.lanes.merging(b.lanes, uniquingKeysWith: +)) }
    static func - (a: Values, b: Values) -> Values {
        Values(lanes: a.lanes.merging(b.lanes.mapValues { -$0 }, uniquingKeysWith: +))
    }

    mutating func scale(by factor: Double) {
        for key in lanes.keys { lanes[key]! *= factor }
    }

    var magnitudeSquared: Double { lanes.values.reduce(0) { $0 + ($1 * $1).sum() } }
}
