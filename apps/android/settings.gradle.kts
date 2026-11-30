pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "CountRoster"
include(":core")
// `-PcoreOnly` builds and tests :core alone — no Android SDK needed.
if (!providers.gradleProperty("coreOnly").isPresent) include(":app")
