plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "dev.asanchezbl.tarn.watch"
    compileSdk { version = release(37) { minorApiLevel = 2 } }

    defaultConfig {
        // The same id and the same signature as the phone app: that is what lets the two talk to each other.
        applicationId = "dev.asanchezbl.tarn"
        // Wear OS 6. From there on the system hands the back swipe to the app, which the zoom needs.
        minSdk = 36
        targetSdk = 37
        versionCode = 1015
        versionName = "1.1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // Keep in step with the phone app.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    buildFeatures { compose = true }
    lint { disable += setOf("PluralsCandidate", "UseKtx") }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all { test ->
                test.setForkEvery(1)
                providers.gradleProperty("tarn.shots").orNull?.let { test.systemProperty("tarn.shots", it) }
                providers.gradleProperty("tarn.face").orNull?.let { test.systemProperty("tarn.face", it) }
                providers.gradleProperty("tarn.reel").orNull?.let { test.systemProperty("tarn.reel", it) }
                providers.gradleProperty("robolectric.repo").orNull?.let { test.systemProperty("robolectric.dependency.repo.url", it) }
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":core:shared"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.wear.foundation)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.core.ktx)
    implementation(libs.work.runtime)
    implementation(libs.coroutines.android)
    implementation(libs.play.wearable)
    implementation(libs.wear.input)
    implementation(libs.wear.tiles)
    implementation(libs.wear.complications)
    implementation(libs.concurrent.futures)
    implementation(libs.wear.protolayout)

    testImplementation(testFixtures(project(":core:forecast")))
    testImplementation(libs.wear.tiles.testing)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.test.core)
}
