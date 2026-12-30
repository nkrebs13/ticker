The Compose version is in `compose/` and the SwiftUI version in `swift/`. They should behave the same, so change both.

Before you open a pull request, run `swift test`, and in `compose/` run `./gradlew spotlessApply check`.
If you changed the Kotlin API, also run `./gradlew updateLegacyAbi`.
