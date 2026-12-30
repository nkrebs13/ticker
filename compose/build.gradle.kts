plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.compose) apply false
    alias(libs.plugins.compose.compiler) apply false
    alias(libs.plugins.maven.publish) apply false
    alias(libs.plugins.spotless)
}

spotless {
    kotlin {
        target("*/src/**/*.kt", "sample/android/src/**/*.kt")
        ktlint("1.8.0")
    }
    kotlinGradle {
        target("**/*.gradle.kts")
        ktlint("1.8.0")
    }
}

// The JS and Wasm setups unpack Node and Yarn into the same folders. Kotlin runs them side by side, so on a
// clean machine one could use a file that the other was still writing.
val unpack = listOf("kotlinNodeJsSetup", "kotlinWasmNodeJsSetup", "kotlinYarnSetup", "kotlinWasmYarnSetup")
tasks.configureEach {
    val index = unpack.indexOf(name)
    if (index >= 0) mustRunAfter(unpack.take(index))
    if (name in setOf("kotlinNpmInstall", "kotlinWasmNpmInstall", "kotlinWasmToolingSetup")) mustRunAfter(unpack)
}
