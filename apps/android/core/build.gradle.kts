import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// The phone app's domain and decisions: a port of server/internal/core,
// backup and jsjson, the web client's display logic, and the mode rules.
// Plain Kotlin with no Android imports, so it is tested on the JVM against a
// real SQLite (sqlite-jdbc, test-only — it never ships in the APK).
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
    testImplementation("org.xerial:sqlite-jdbc:3.46.1.0")
}

tasks.test {
    // The contract tests read the Go sources and golden fixtures they mirror.
    systemProperty("countroster.repoRoot", rootProject.projectDir.parentFile.parentFile.path)
    // Periods are bucketed in an explicit zone; the default only matters for
    // helpers that fall back to it.
    systemProperty("user.timezone", "America/Los_Angeles")
}
