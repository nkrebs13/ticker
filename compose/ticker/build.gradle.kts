import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.library)
    alias(libs.plugins.compose)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.maven.publish)
}

group = "io.github.nkrebs13"
version = "1.0.0"

tasks.check { dependsOn("checkLegacyAbi") }

kotlin {
    explicitApi()
    @OptIn(ExperimentalAbiValidation::class)
    abiValidation { enabled = true }

    android {
        namespace = "io.github.nkrebs13.ticker"
        compileSdk = 36
        minSdk = 21
        aarMetadata { minCompileSdk = 35 }
        compilerOptions { jvmTarget = JvmTarget.JVM_11 }
    }
    jvm {
        compilerOptions { jvmTarget = JvmTarget.JVM_11 }
    }
    iosArm64()
    iosSimulatorArm64()
    js {
        browser { testTask { enabled = false } } // Can't load Skia. Wasm runs the same tests.
        binaries.executable()
    }
    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        browser()
        binaries.executable() // Compose UI tests need it: https://youtrack.jetbrains.com/issue/CMP-4906
    }

    sourceSets {
        commonMain.dependencies {
            api(libs.compose.ui)
            api(libs.compose.animation.core)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.compose.foundation)
            implementation(libs.compose.ui.test)
        }
        jvmTest.dependencies {
            implementation(compose.desktop.currentOs)
        }
    }
}

publishing {
    repositories {
        // Served by GitHub Pages; the release workflow fills it.
        maven(rootDir.resolve("../pages/maven")) { name = "pages" }
    }
}

mavenPublishing {
    publishToMavenCentral(automaticRelease = true)
    // Only releases are signed, so that publishToMavenLocal works without a key.
    if (providers.gradleProperty("signingInMemoryKey").isPresent) signAllPublications()
    pom {
        name = "Ticker"
        description = "Rolling numbers for Jetpack Compose and Compose Multiplatform."
        url = "https://github.com/nkrebs13/ticker"
        licenses {
            license {
                name = "Apache-2.0"
                url = "https://www.apache.org/licenses/LICENSE-2.0"
            }
        }
        developers {
            developer {
                id = "nkrebs13"
                name = "Nathan Krebs"
            }
        }
        scm {
            url = "https://github.com/nkrebs13/ticker"
            connection = "scm:git:https://github.com/nkrebs13/ticker.git"
        }
    }
}
