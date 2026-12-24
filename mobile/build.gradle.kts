plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "dev.asanchezbl.tarn"
    compileSdk { version = release(37) { minorApiLevel = 2 } }

    defaultConfig {
        applicationId = "dev.asanchezbl.tarn"
        minSdk = 31
        targetSdk = 37
        versionCode = 16
        versionName = "1.2.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // Replace with your own key before you publish. The debug key is only for sideloading.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    buildFeatures { compose = true }

    lint { disable += setOf("PluralsCandidate", "UseKtx") }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all { test ->
                // Compose starts its clock once per process, so every screen test class gets its own.
                test.setForkEvery(1)
                // -Ptarn.shots=<folder> saves what the widget draws
                providers.gradleProperty("tarn.shots").orNull?.let { test.systemProperty("tarn.shots", it) }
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
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.core.ktx)
    implementation(libs.work.runtime)
    implementation(libs.coroutines.android)
    implementation(libs.play.wearable)
    implementation(libs.genai.prompt)

    testImplementation(testFixtures(project(":core:forecast")))
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.test.core)
    testImplementation(libs.coroutines.test)
    // Only to check the document of the moving widget against.
    testImplementation(libs.remote.creation)
}
