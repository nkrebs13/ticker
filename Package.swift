// swift-tools-version: 6.1
import PackageDescription

let package = Package(
    name: "Ticker",
    platforms: [.iOS(.v17), .macOS(.v14), .tvOS(.v17), .watchOS(.v10), .visionOS(.v1)],
    products: [.library(name: "Ticker", targets: ["Ticker"])],
    targets: [
        .target(name: "Ticker", path: "swift/Sources"),
        .testTarget(name: "TickerTests", dependencies: ["Ticker"], path: "swift/Tests"),
    ]
)
