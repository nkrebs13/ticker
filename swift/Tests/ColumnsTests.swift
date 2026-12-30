import SwiftUI
import Testing
@testable import Ticker

@Suite struct ColumnsTests {
    @Test(arguments: [(9, 0, 1, 10), (9, 0, -1, 0), (9, 0, 0, 10), (0, 9, 0, -1), (3, 5, 0, 5)])
    func rollsTheWayItIsTold(from: Int, to: Int, way: Int, slot: Int) {
        var columns = columns("\(from)")
        columns.change(to: "\(to)", way: way)
        #expect(columns.all[0].slot == slot)
    }

    @Test func aChangeStartsFromWhatIsOnScreen() {
        var columns = columns("1")
        columns.change(to: "9", way: 1)
        let halfway = Pose(left: 0, width: 10, slot: 4.4, alpha: 1, line: line)
        columns.change(to: "3", way: 1, poses: [columns.all[0].id: halfway])
        #expect(columns.all[0].slot == 13)
        columns.change(to: "7", way: 0, poses: [columns.all[0].id: halfway])
        #expect(columns.all[0].slot == 7)
    }

    @Test func newColumnsRollInNextToTheirNeighbor() {
        var columns = columns("$9")
        columns.change(to: "$10", way: 1)
        let entering = columns.all[1]
        let start = entering.pose(.zero)
        #expect(start == Pose(left: 10, width: 10, slot: 0, alpha: 0, line: line))
        #expect(entering.pose(entering.target) == Pose(left: 10, width: 10, slot: 1, alpha: 1, line: line))
        #expect(entering.face(at: 0) == nil)
        #expect(entering.face(at: 1)?.text == "1")
    }

    @Test(arguments: [1, -1]) func leavingColumnsRollOnFromWhereTheyAre(way: Int) {
        var columns = columns("15")
        columns.change(to: "95", way: 1)
        let pose = Pose(left: 0, width: 10, slot: 4.4, alpha: 1, line: line)
        columns.change(to: "5", way: way, poses: [columns.all[0].id: pose])
        let leaving = columns.all.first { $0.isLeaving }!
        #expect(leaving.face(at: 4) != nil && leaving.face(at: 5) != nil, "still in view")
        #expect(leaving.face(at: leaving.slot) == nil)
        #expect(abs(Double(leaving.slot) - 4.4) < 3)
    }

    @Test func columnsThatHaveLeftAreForgotten() {
        var columns = columns("10")
        for _ in 0..<50 {
            columns.change(to: "9", way: -1)
            columns.change(to: "10", way: 1)
        }
        #expect(columns.all.count <= 4)
    }

    @Test func missingLanesCountAsZero() {
        let a = Values(lanes: [1: Lanes(repeating: 2)])
        let b = Values(lanes: [2: Lanes(repeating: 3)])
        #expect((a - b).lanes == [1: Lanes(repeating: 2), 2: Lanes(repeating: -3)])
        #expect(b + (a - b) == Values(lanes: [1: Lanes(repeating: 2), 2: .zero]))
        #expect(a.magnitudeSquared == 32)
    }

    private func columns(_ text: String) -> Columns { Columns(Cell.parse(text), at: spans(text), line: line) }
}

private let line = Line(baseline: 10, height: 12)

/// Every character is 10 points wide.
private func spans(_ text: String) -> [Span] {
    Cell.parse(text).map { Span(left: Double($0.start) * 10, width: Double($0.end - $0.start) * 10) }
}

private extension Columns {
    mutating func change(to text: String, way: Int, poses: [Int: Pose] = [:]) {
        let new = Cell.parse(text)
        change(to: new, at: spans(text), line: line, origins: Difference(from: cells, to: new).origins, way: way, poses: poses)
    }
}
