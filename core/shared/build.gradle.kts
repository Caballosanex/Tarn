plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
}

// What the phone and the watch have in common on Android: storage, position, words, the link between them.
android {
    namespace = "dev.asanchezbl.tarn.shared"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig { minSdk = 31 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    lint { disable += setOf("PluralsCandidate", "UseKtx") }
}

dependencies {
    api(project(":core:forecast"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.core.ktx)
    implementation(libs.coroutines.android)
    implementation(libs.coroutines.play)
    implementation(libs.play.wearable)
}
