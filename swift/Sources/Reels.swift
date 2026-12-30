import SwiftUI

/// Where the text puts its characters, and the size of its font.
struct Metrics: Equatable {
    let spans: [Span]
    let line: Line
    let bounds: CGRect

    init?(_ layout: Text.Layout, cells: [Cell]) {
        guard let row = layout.first, layout.count == 1 else { return nil }
        let glyphs = row.flatMap { run in run.map { $0 } }
        var spans = [Span?](repeating: nil, count: cells.count)
        for glyph in glyphs {
            guard let character = glyph.characterIndices.min() else { continue }
            let offset = character.offset
            guard let cell = cells.firstIndex(where: { ($0.start..<$0.end).contains(offset) }) else { continue }
            let rect = glyph.typographicBounds.rect
            let left = min(spans[cell]?.left ?? .infinity, rect.minX)
            let right = max(spans[cell].map { $0.left + $0.width } ?? -.infinity, rect.maxX)
            spans[cell] = Span(left: left, width: right - left)
        }
        // A truncated text has characters without a place.
        let found = spans.compactMap { $0 }
        guard found.count == cells.count else { return nil }
        self.spans = found
        let bounds = row.typographicBounds
        line = Line(baseline: bounds.origin.y, height: bounds.ascent + bounds.descent)
        self.bounds = bounds.rect
    }
}

private extension Text.Layout.CharacterIndex {
    /// The position in the text, in UTF-16 code units. The type is a frozen struct around it, without an accessor.
    var offset: Int { unsafeBitCast(self, to: Int.self) }
}

extension Line {
    /// The font size. Fonts are roughly this much taller than their size.
    var em: Double { height / 1.2 }

    /// Distance between two digits on a reel.
    var pitch: Double { em * 1.1 }
    var fade: Double { em * 0.2 }

    /// The window through which reels are seen. It fades at the top and bottom, clear of a digit at rest.
    var window: ClosedRange<Double> { (baseline - em * 0.78 - fade)...(baseline + em * 0.16 + fade) }
}

/// Draws the columns while they move.
struct Reels: View, Animatable {
    let columns: Columns
    nonisolated var values: Values
    let text: AttributedString
    let metrics: Metrics
    let memory: Memory

    nonisolated var animatableData: Values {
        get { values }
        set { values = newValue }
    }

    var body: some View {
        let poses = Dictionary(uniqueKeysWithValues: columns.all.map { ($0.id, $0.pose(values.lanes[$0.id] ?? .zero)) })
        let _ = memory.poses = poses
        let line = columns.all.first.flatMap { poses[$0.id]?.line } ?? metrics.line
        // Everything that may show: the text, the window, and columns on their way out.
        let top = min(line.window.lowerBound, metrics.bounds.minY)
        let bottom = max(line.window.upperBound, metrics.bounds.maxY)
        let left = metrics.bounds.minX - line.em / 2
        let right = columns.all.map { max($0.left, $0.start.left) + max($0.width, $0.start.width) }.max() ?? 0
        let area = CGRect(x: left, y: top, width: max(right, metrics.bounds.maxX) + line.em / 2 - left, height: bottom - top)
        Canvas { context, _ in
            context.translateBy(x: -area.minX, y: -area.minY)
            Painter(bounds: metrics.bounds, line: line, area: area, text: text, memory: memory).draw(columns.all.map { ($0, poses[$0.id]!) }, in: context)
        }
        .frame(width: area.width, height: area.height)
        .offset(x: area.minX, y: area.minY)
        .allowsHitTesting(false)
    }
}

struct Glyph {
    let text: GraphicsContext.ResolvedText
    let size: CGSize
    let baseline: Double
}

private struct Painter {
    /// The bounds of the text, which a gradient spans.
    let bounds: CGRect
    let line: Line
    let area: CGRect
    let text: AttributedString
    let memory: Memory

    func draw(_ columns: [(Column, Pose)], in context: GraphicsContext) {
        var rolling: [(Column, Pose)] = []
        for (column, pose) in columns {
            if column.isLeaving || pose.alpha < 1 || pose.slot != Double(column.slot) {
                rolling.append((column, pose))
            } else {
                draw(column, column.slot, pose, in: context)
            }
        }
        context.drawLayer { layer in
            layer.clip(to: Path(area))
            for (column, pose) in rolling {
                let slot = Int(pose.slot.rounded(.down))
                draw(column, slot, pose, in: layer)
                draw(column, slot + 1, pose, in: layer)
            }
            layer.blendMode = .destinationIn
            let window = line.window
            let edge = line.fade / (window.upperBound - window.lowerBound)
            let gradient = Gradient(stops: [
                .init(color: .clear, location: 0), .init(color: .black, location: edge),
                .init(color: .black, location: 1 - edge), .init(color: .clear, location: 1),
            ])
            layer.fill(Path(area.insetBy(dx: -1, dy: -1)), with: .linearGradient(
                gradient, startPoint: CGPoint(x: 0, y: window.lowerBound), endPoint: CGPoint(x: 0, y: window.upperBound)
            ))
        }
    }

    private func draw(_ column: Column, _ slot: Int, _ pose: Pose, in context: GraphicsContext) {
        guard let face = column.face(at: slot) else { return }
        let glyph = glyph(face, in: context)
        let size = glyph.size
        guard size.height > 0 else { return }
        // Text may have been scaled down to fit.
        let scale = line.height / fullHeight(in: context)
        let left = pose.left + (pose.width - size.width * scale) / 2
        let top = line.baseline + (Double(slot) - pose.slot) * line.pitch - glyph.baseline * scale
        // A gradient spans the whole text, of which every glyph shows its part.
        var text = glyph.text
        text.shading = .style(.foreground.in(CGRect(
            x: (bounds.minX - left) / scale, y: (bounds.minY - top) / scale,
            width: bounds.width / scale, height: bounds.height / scale
        )))
        var context = context
        context.opacity *= min(max(pose.alpha, 0), 1)
        context.translateBy(x: left, y: top)
        context.scaleBy(x: scale, y: scale)
        context.draw(text, at: .zero, anchor: .topLeading)
    }

    /// How high the line is when it doesn't shrink to fit.
    private func fullHeight(in context: GraphicsContext) -> Double {
        if let height = memory.fullHeight { return height }
        let height = context.resolve(Text(text)).measure(in: CGSize(width: 10_000, height: 10_000)).height
        memory.fullHeight = height
        return height
    }

    /// Preparing a glyph takes longer than drawing it, so each is prepared once per roll.
    private func glyph(_ face: Face, in context: GraphicsContext) -> Glyph {
        if let glyph = memory.glyphs[face] { return glyph }
        let resolved = context.resolve(Text(AttributedString(face.text, attributes: face.attributes)))
        let size = resolved.measure(in: CGSize(width: 10_000, height: 10_000))
        let glyph = Glyph(text: resolved, size: size, baseline: resolved.firstBaseline(in: size))
        memory.glyphs[face] = glyph
        return glyph
    }
}
