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
// :core is plain Kotlin (the mode rules, JVM-tested); :app is the Android
// shell around it and needs the Android SDK. -PcoreOnly leaves :app out, for
// a machine without one.
include(":core")
if (!providers.gradleProperty("coreOnly").isPresent) {
    include(":app")
}
