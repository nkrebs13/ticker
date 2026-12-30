import SwiftUI
import Ticker

@main
struct SampleApp: App {
    var body: some Scene {
        WindowGroup { SampleView() }
    }
}

struct SampleView: View {
    @State private var followers = 998_700
    @State private var quantity = 9

    var body: some View {
        ScrollView {
            VStack(spacing: 12) {
                Price().padding(.vertical, 40)
                Card("Followers") {
                    Ticker(followers, format: .number.notation(.compactName))
                    Stepper("Followers", value: $followers, step: 600)
                }
                Card("Time left") { Countdown() }
                Card("Quantity") {
                    Ticker("\(quantity)")
                    Stepper("Quantity", value: $quantity)
                }
            }
            .padding(24)
        }
        .labelsHidden()
    }
}

/// A price that flashes green or red.
private struct Price: View {
    @State private var price = 994.12
    @State private var flash = Color.primary

    var body: some View {
        Ticker(price, format: .currency(code: "USD"))
            .font(.system(size: 60, weight: .semibold))
            .minimumScaleFactor(0.5)
            .foregroundStyle(flash)
            .task {
                while (try? await Task.sleep(for: .seconds(.random(in: 0.6...2.4)))) != nil {
                    let change = Double.random(in: -4...4.8)
                    price += change
                    flash = change < 0 ? .red : .green
                    try? await Task.sleep(for: .seconds(0.5))
                    withAnimation(.easeOut(duration: 0.4)) { flash = .primary }
                }
            }
    }
}

private struct Countdown: View {
    @State private var seconds = 3_605

    var body: some View {
        Ticker(Duration.seconds(seconds), format: .time(pattern: seconds < 3_600 ? .minuteSecond : .hourMinuteSecond))
            .task {
                while (try? await Task.sleep(for: .seconds(1))) != nil {
                    seconds = seconds == 0 ? 3_605 : seconds - 1
                }
            }
    }
}

private struct Card<Content: View>: View {
    private let label: String
    private let content: Content

    init(_ label: String, @ViewBuilder content: () -> Content) {
        self.label = label
        self.content = content()
    }

    var body: some View {
        HStack(spacing: 16) {
            Text(label).foregroundStyle(.secondary)
            Spacer()
            content.font(.title.weight(.medium))
        }
        .padding(20)
        .background(.quaternary.opacity(0.5), in: .rect(cornerRadius: 20))
    }
}

#Preview { SampleView() }
