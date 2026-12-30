<div align="center">

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/hero-dark.gif">
  <img src="docs/hero-light.gif" width="500" alt="A price rolling up and down">
</picture>

# Ticker

Rolling numbers for Android and iOS

</div>

Ticker shows a number and rolls its digits when the number changes, like an odometer. There is a version for Compose and one for SwiftUI, and they look the same.

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/formats-dark.gif">
  <img src="docs/formats-light.gif" alt="Followers, a countdown, euros and a gradient percentage">
</picture>

## Android

```kotlin
// settings.gradle.kts, in dependencyResolutionManagement
repositories {
    maven("https://nkrebs13.github.io/ticker/maven")
}

// build.gradle.kts
implementation("io.github.nkrebs13:ticker:1.0.0")
```

```kotlin
Ticker(
    text = "$1,234.56",
    style = MaterialTheme.typography.displayLarge.copy(
        color = MaterialTheme.colorScheme.onSurface,
    ),
)
```

It also works in Compose Multiplatform apps on iOS, desktop and web. [Try it in your browser.](https://nkrebs13.github.io/ticker/)

## iOS

Add `https://github.com/nkrebs13/ticker` in Xcode under **File › Add Package Dependencies**.

```swift
Ticker(price, format: .currency(code: "USD"))
    .font(.largeTitle)
```

It needs iOS 17 and also runs on macOS, tvOS, watchOS and visionOS.

## How it behaves

- Digits roll up when the number grows and down when it shrinks. You can also choose the direction.
- If the number changes again while it is rolling, it carries on to the new number from where it is.
- Prices, clocks and percentages work in any language.
- Screen readers read the number, and nothing rolls for people who turned animations off.

Inspired by [Robinhood's Ticker](https://github.com/robinhood/ticker) for Android Views.
