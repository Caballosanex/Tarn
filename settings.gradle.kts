pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "tarn"
include(":mobile", ":wear", ":face")
// What the apps have in common.
include(":core:scene", ":core:forecast", ":core:shared")
