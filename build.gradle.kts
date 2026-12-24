import com.android.build.api.dsl.ApplicationExtension

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
}

// All three apps are signed with a debug key, and the phone and the watch only talk to each other when it is the same one.
// Every computer has a debug key of its own. To update apps that were signed on another, put
// tarn.keystore=/path/to/that/debug.keystore in ~/.gradle/gradle.properties.
val keystore = providers.gradleProperty("tarn.keystore")
subprojects {
    plugins.withId("com.android.application") {
        extensions.configure<ApplicationExtension> {
            signingConfigs.getByName("debug") { keystore.orNull?.let { storeFile = file(it) } }
        }
    }
}
