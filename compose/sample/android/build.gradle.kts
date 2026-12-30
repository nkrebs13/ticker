plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
}

android {
    namespace = "io.github.nkrebs13.ticker.sample.android"
    compileSdk = 36
    defaultConfig {
        applicationId = "io.github.nkrebs13.ticker.sample"
        minSdk = 23
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
    }
    buildTypes {
        release {
            optimization { enable = true }
            signingConfig = signingConfigs["debug"]
        }
    }
}

dependencies {
    implementation(project(":sample"))
    implementation(libs.activity.compose)
}
