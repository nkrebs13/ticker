#if os(macOS)
import AppKit
import SwiftUI
import Testing
@testable import Ticker

/// Runs tickers in a window and compares what they draw with `Text`.
@MainActor @Suite(.serialized) struct TickerTests {
    private struct Case<Style: ViewModifier>: View {
        let text: AttributedString
        let direction: TickerDirection
        let animation: Animation
        let isTicker: Bool
        let style: Style

        var body: some View {
            Group {
                if isTicker { Ticker(text, direction: direction, animation: animation) } else { Text(text).lineLimit(1) }
            }
            .modifier(style)
            .fixedSize(horizontal: false, vertical: true)
            .frame(width: 300, height: 80)
            .background(.white)
            .environment(\.colorScheme, .light)
        }
    }

    private struct Plain: ViewModifier {
        func body(content: Content) -> some View { content.font(.system(size: 40)) }
    }

    private struct Styled: ViewModifier {
        func body(content: Content) -> some View {
            content.font(.system(size: 40, weight: .bold, design: .rounded)).kerning(3)
                .foregroundStyle(.linearGradient(colors: [.red, .blue], startPoint: .leading, endPoint: .trailing))
                .frame(maxWidth: .infinity, alignment: .trailing)
        }
    }

    private struct Small: ViewModifier {
        func body(content: Content) -> some View {
            content.font(.system(size: 90)).minimumScaleFactor(0.2).frame(width: 150)
        }
    }

    @Test func looksLikeTextBeforeAndAfterRolling() async throws {
        try await compare(Plain())
        try await compare(Styled())
        try await compare(Small())
        try await compare(Plain()) { text in
            var dollars = AttributedString(text.dropLast(3)), cents = AttributedString(text.suffix(2))
            cents.font = .system(size: 20)
            cents.baselineOffset = 14
            dollars[dollars.startIndex..<dollars.index(afterCharacter: dollars.startIndex)].foregroundColor = .red
            return dollars + cents
        }
    }

    private func compare(
        _ style: some ViewModifier,
        from old: String = "$999.99",
        to new: String = "$1,234.56",
        styled: (String) -> AttributedString = { AttributedString($0) }
    ) async throws {
        let stage = Stage()
        func show(_ text: String, isTicker: Bool = true) {
            stage.show(Case(text: styled(text), direction: .automatic, animation: .smooth, isTicker: isTicker, style: style))
        }
        show(old, isTicker: false)
        let before = try await stage.picture()
        show(new, isTicker: false)
        let after = try await stage.picture()
        #expect(difference(before, after) > 1)

        let ticker = Stage()
        func roll(_ text: String) {
            ticker.show(Case(text: styled(text), direction: .automatic, animation: .smooth(duration: 0.8), isTicker: true, style: style))
        }
        roll(old)
        #expect(difference(try await ticker.picture(), before) < 1)
        roll(new)
        let rolling = try await ticker.picture(after: .milliseconds(250))
        #expect(min(difference(rolling, before), difference(rolling, after)) > 2, "rolls")
        #expect(ink(rolling) > ink(before) / 3, "stays visible")
        #expect(difference(try await ticker.picture(after: .seconds(2)), after) < 1, "settles")
    }

    @Test func formattedValuesRollTheRightWay() async throws {
        // The text alone reads as 999 to 1, which is down.
        let compact = IntegerFormatStyle<Int>.number.notation(.compactName).locale(Locale(identifier: "en_US"))
        func frame(_ view: (Int) -> Ticker) async throws -> [UInt8] {
            let stage = Stage()
            stage.show(view(999_000).font(.system(size: 40)).frame(width: 300, height: 80))
            try await Task.sleep(for: .milliseconds(200))
            stage.show(view(1_000_000).font(.system(size: 40)).frame(width: 300, height: 80))
            return try await stage.picture(after: .seconds(5))
        }
        let value = try await frame { Ticker($0, format: compact, animation: .linear(duration: 10)) }
        let up = try await frame { Ticker(compact.format($0), direction: .up, animation: .linear(duration: 10)) }
        let down = try await frame { Ticker(compact.format($0), direction: .down, animation: .linear(duration: 10)) }
        #expect(difference(value, up) < difference(value, down))
    }

    @Test func formatsInTheLocaleOfTheEnvironment() async throws {
        let ticker = Stage(), text = Stage()
        let german = Locale(identifier: "de_DE")
        ticker.show(Ticker(1_234.5, format: .number).frame(width: 300, height: 80).environment(\.locale, german))
        text.show(Text(verbatim: "1.234,5").frame(width: 300, height: 80))
        #expect(difference(try await ticker.picture(), try await text.picture()) < 1)
    }

    @Test(arguments: ["ar_EG", "ar_AE", "he_IL", "fa_IR", "en_US", "de_CH", "hi_IN"])
    func currenciesOfTheWorldRoll(locale: String) async throws {
        let price = FloatingPointFormatStyle<Double>.Currency(code: "EUR", locale: Locale(identifier: locale))
        try await compare(Plain(), from: price.format(-999.99), to: price.format(1_234.56))
    }

    @Test func aBouncyAnimationOnShrinkingTextIsFine() async throws {
        let ticker = Stage()
        for text in ["$5", "$1,234,567.89", "$5"] {
            ticker.show(Case(
                text: AttributedString(text), direction: .automatic, animation: .spring(duration: 0.5, bounce: 0.9),
                isTicker: true, style: Small()
            ))
            _ = try await ticker.picture(after: .milliseconds(700))
        }
    }

    @Test func textThatIsClearedOrTooLongIsForgotten() async throws {
        for missing in ["", "$1,000,000,000,000,000"] {
            let ticker = Stage(), fresh = Stage()
            func show(_ text: String, on stage: Stage) {
                stage.show(Case(
                    text: AttributedString(text), direction: .automatic, animation: .linear(duration: 1),
                    isTicker: true, style: Plain()
                ))
            }
            show("$999.99", on: ticker)
            _ = try await ticker.picture()
            show(missing, on: ticker)
            _ = try await ticker.picture()
            show("$5.00", on: ticker)
            show("$5.00", on: fresh)
            #expect(difference(try await ticker.picture(), try await fresh.picture()) < 1, "after \(missing)")
        }
    }

    @Test func survivesAnyTextAtAnyTime() async throws {
        let ticker = Stage()
        let texts = ["", "5", "—", "1e9", "👩🏽‍🚀 3", "٣٫٥ ر.س", "1.2.3.4", "...", "5\n6", "12:", "  7  ", "", "$999.99", "$1,234.56"]
        for text in texts {
            ticker.show(Case(text: AttributedString(text), direction: .automatic, animation: .smooth(duration: 0.2), isTicker: true, style: Plain()))
            try await Task.sleep(for: .milliseconds(30))
        }
        let settled = try await ticker.picture(after: .seconds(1.5))
        let text = Stage()
        text.show(Case(text: AttributedString(texts.last!), direction: .automatic, animation: .smooth, isTicker: false, style: Plain()))
        #expect(difference(try await text.picture(), settled) < 1)
    }
}

/// How much of a picture isn't background.
private func ink(_ picture: [UInt8]) -> Int { picture.reduce(0) { $0 + 255 - Int($1) } }

/// The average difference per color channel, from 0 to 255. Text shrunk to fit is off by a fraction of a pixel.
private func difference(_ a: [UInt8], _ b: [UInt8]) -> Double {
    guard a.count == b.count else { return 255 }
    return Double(zip(a, b).reduce(0) { $0 + abs(Int($1.0) - Int($1.1)) }) / Double(a.count)
}

@MainActor private final class Stage {
    private let window = NSWindow(
        contentRect: CGRect(x: 0, y: 0, width: 300, height: 80), styleMask: .borderless, backing: .buffered, defer: false
    )
    private var host: NSHostingView<AnyView>?

    func show(_ view: some View) {
        if let host { host.rootView = AnyView(view) } else {
            host = NSHostingView(rootView: AnyView(view))
            window.contentView = host
            window.orderFrontRegardless()
        }
    }

    func picture(after delay: Duration = .milliseconds(300)) async throws -> [UInt8] {
        try await Task.sleep(for: delay)
        let view = try #require(host)
        let image = try #require(view.bitmapImageRepForCachingDisplay(in: view.bounds))
        view.cacheDisplay(in: view.bounds, to: image)
        return Array(UnsafeBufferPointer(start: image.bitmapData, count: image.bytesPerPlane))
    }
}
#endif
