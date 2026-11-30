import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// :core is plain Kotlin: every decision the app makes about its two modes,
// with no Android in it, so its tests run on any JVM (no SDK needed:
// ./gradlew --no-daemon -PcoreOnly :core:test).
plugins {
    id("org.jetbrains.kotlin.jvm")
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}
