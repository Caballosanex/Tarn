plugins {
    alias(libs.plugins.android.application)
}

/** The watch face: a document and pictures, no code. Its weather comes from FacePicture in the watch app. */
android {
    namespace = "dev.asanchezbl.tarn.face"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    enableKotlin = false

    defaultConfig {
        // Named in the watch app's manifest as a face that may show its picture.
        applicationId = "dev.asanchezbl.tarn.face"
        minSdk = 36
        targetSdk = 37
        versionCode = 2
        versionName = "1.1"
    }

    buildTypes {
        release {
            // With no code to keep, this leaves the generated classes out: a face with classes is refused.
            isMinifyEnabled = true
            // The system finds the document by its name, which the shrinker cannot know.
            isShrinkResources = false
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    // Every resource is reached by name from the document.
    lint { disable += setOf("UnusedResources", "NotShrinkingResources") }
}
