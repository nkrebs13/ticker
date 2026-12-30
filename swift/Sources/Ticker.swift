import SwiftUI

/// Text whose digits roll when it changes.
///
/// Pass text the way you want it to read, in any currency, locale or unit. Digits roll in the direction the number moved,
/// and a change midway keeps the speed of the roll. Style it like `Text`.
///
/// ```swift
/// Ticker("$1,234.56").font(.largeTitle)
/// ```
public struct Ticker: View {
    private let content: (Locale) -> AttributedString
    private let value: Any?
    private let trend: (Memory) -> Int?
    private let direction: TickerDirection
    private let animation: Animation

    @State private var shown: AttributedString?
    @State private var columns = Columns()
    @State private var isMoving = false
    @State private var truncations = 0
    @State private var memory: Memory
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.locale) private var locale

    /// - Parameters:
    ///   - text: What to show, on one line.
    ///   - direction: Which way digits roll.
    ///   - animation: How digits move and how the width follows.
    public init(_ text: String, direction: TickerDirection = .automatic, animation: Animation = .smooth) {
        self.init(AttributedString(text), direction: direction, animation: animation)
    }

    /// Styled text, such as a price with small cents.
    public init(_ text: AttributedString, direction: TickerDirection = .automatic, animation: Animation = .smooth) {
        self.init(direction: direction, animation: animation, value: nil, content: { _ in text }, trend: { _ in nil })
    }

    /// Formats a value and rolls its digits when it changes.
    ///
    /// ```swift
    /// Ticker(price, format: .currency(code: "USD"))
    /// ```
    ///
    /// It also gets the direction right where the text alone can't tell, such as `999K` to `1.2M`, or a date.
    public init<Format: FormatStyle>(
        _ value: Format.FormatInput,
        format: Format,
        direction: TickerDirection = .automatic,
        animation: Animation = .smooth
    ) where Format.FormatInput: Comparable, Format.FormatOutput == String {
        self.init(
            direction: direction,
            animation: animation,
            value: value,
            content: { locale in AttributedString(format.locale(locale).format(value)) },
            trend: { memory in
                guard let old = memory.value as? Format.FormatInput, old != value else { return nil }
                return value > old ? 1 : -1
            }
        )
    }

    private init(
        direction: TickerDirection,
        animation: Animation,
        value: Any?,
        content: @escaping (Locale) -> AttributedString,
        trend: @escaping (Memory) -> Int?
    ) {
        self.direction = direction
        self.animation = animation
        self.value = value
        self.content = content
        self.trend = trend
        _memory = State(initialValue: Memory(value: value))
    }

    public var body: some View {
        let text = content(locale)
        let shown = shown ?? text
        // The real text lays itself out and shows while nothing moves, so everything `Text` does works here too.
        label(shown)
            .id(truncations)
            .modifier(Hidden(isHidden: isMoving).ignoredByLayout())
            // SwiftUI holds back the layout of a gradient text while it changes, so a plain copy reports it.
            .background { if isMoving { label(shown).foregroundStyle(.black).hidden() } }
            .overlay(alignment: .topLeading) {
                if isMoving, let metrics = memory.metrics {
                    Reels(columns: columns, values: columns.targets, text: shown, metrics: metrics, memory: memory)
                }
            }
            .onChange(of: text, initial: true) { change(to: text) }
            .accessibilityRepresentation { Text(text) }
    }

    private func label(_ shown: AttributedString) -> some View {
        Text(shown)
            .customAttribute(Source(text: shown))
            .lineLimit(1)
            .contentTransition(.identity)
            .onPreferenceChange(Text.LayoutKey.self) { layouts in lay(out: layouts.first?.layout, of: shown) }
    }

    /// Starts a change. The columns follow in `lay(out:)`, once the new text knows where its characters are.
    private func change(to text: AttributedString) {
        defer { memory.value = value }
        if shown == nil { return shown = text }
        if reduceMotion || columns.all.isEmpty || text.characters.isEmpty {
            memory.metrics = nil
            settle()
            shown = text
            return
        }
        let way = switch direction {
        case .automatic: trend(memory)
        case .up: 1
        case .down: -1
        case .shortest: 0
        }
        memory.pending = Memory.Change(text: text, way: way)
        isMoving = true
        withAnimation(animation) { shown = text }
        // If the text can't be laid out, it just shows.
        Task {
            try? await Task.sleep(for: .milliseconds(100))
            if memory.pending != nil {
                memory.metrics = nil
                settle()
            }
        }
    }

    private func lay(out layout: Text.Layout?, of shown: AttributedString) {
        // SwiftUI may still report the layout of the text before.
        if let change = memory.pending, change.text != shown { return }
        guard let layout, layout.contains(where: { $0.contains { $0[Source.self]?.text == shown } }) else { return }
        let cells = Cell.parse(shown)
        let metrics = Metrics(layout, cells: cells)
        if metrics == memory.metrics, memory.pending == nil { return }
        defer { if memory.metrics != metrics { memory.metrics = metrics } }
        guard let metrics, let change = memory.pending else {
            if let metrics, isMoving, columns.cells == cells {
                columns.place(at: metrics.spans, line: metrics.line)
            } else {
                // Truncated text lays itself out over and over while its size animates. A new one doesn't animate.
                if metrics == nil { truncations += 1 }
                memory.metrics = metrics
                settle(on: cells)
            }
            return
        }
        memory.pending = nil
        memory.changes += 1
        let changes = memory.changes
        let difference = Difference(from: columns.cells, to: cells)
        var next = columns
        next.change(
            to: cells, at: metrics.spans, line: metrics.line,
            origins: difference.origins, way: change.way ?? difference.trend, poses: memory.poses
        )
        withAnimation(animation, completionCriteria: .removed) {
            columns = next
        } completion: {
            if memory.changes == changes { settle(on: cells) }
        }
    }

    /// Stops all movement and shows the text itself. Without cells, the next text just appears.
    private func settle(on cells: [Cell] = []) {
        memory.pending = nil
        memory.changes += 1
        memory.poses = [:]
        memory.forgetGlyphs()
        isMoving = false
        columns = memory.metrics.map { Columns(cells, at: $0.spans, line: $0.line) } ?? Columns()
    }
}

/// Which way digits roll.
public enum TickerDirection: Sendable {
    /// Up when the number grows, down when it shrinks.
    case automatic
    /// Always up.
    case up
    /// Always down.
    case down
    /// Whichever way is closest, each digit on its own.
    case shortest
}

/// What a ticker keeps between updates without causing any.
final class Memory {
    struct Change {
        let text: AttributedString
        /// The direction, if it doesn't depend on the text.
        let way: Int?
    }

    var value: Any?
    var pending: Change?
    var changes = 0
    /// How the shown text is laid out.
    var metrics: Metrics? {
        didSet { if metrics?.line != oldValue?.line { forgetGlyphs() } }
    }
    var glyphs: [Face: Glyph] = [:]
    var fullHeight: Double?
    /// Where the columns are on screen right now.
    var poses: [Int: Pose] = [:]

    init(value: Any?) { self.value = value }

    func forgetGlyphs() {
        glyphs = [:]
        fullHeight = nil
    }
}

/// Tells which text a layout is of.
private struct Source: TextAttribute {
    let text: AttributedString
}

/// Moves the text out of sight at once. Opacity would fade.
private struct Hidden: GeometryEffect {
    let isHidden: Bool

    func effectValue(size: CGSize) -> ProjectionTransform {
        ProjectionTransform(CGAffineTransform(translationX: isHidden ? 100_000 : 0, y: 0))
    }
}
