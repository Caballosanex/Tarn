plugins {
    alias(libs.plugins.kotlin.jvm)
}

// Pure Kotlin on purpose: the phone, the watch, the widget and the browser preview all share this renderer.
kotlin { jvmToolchain(21); compilerOptions { jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17 } }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }

dependencies {
    testImplementation(libs.junit)
}
