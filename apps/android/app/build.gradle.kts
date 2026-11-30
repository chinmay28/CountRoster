import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Release signing comes from the environment (CI secrets); without it a
// release build is signed with the debug key.
val keystorePath: String? = System.getenv("COUNTROSTER_KEYSTORE")

android {
    namespace = "io.github.chinmay28.countroster"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.chinmay28.countroster"
        minSdk = 26
        targetSdk = 36
        // The calendar version and its commit count, passed in by
        // scripts/build-android.sh from scripts/version.mjs. The count is
        // monotonic, which is exactly what versionCode must be.
        versionCode = (findProperty("countroster.versionCode") as String?)?.toIntOrNull()?.coerceAtLeast(1) ?: 1
        versionName = (findProperty("countroster.versionName") as String?) ?: "dev"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (keystorePath != null) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("COUNTROSTER_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("COUNTROSTER_KEY_ALIAS")
                keyPassword = System.getenv("COUNTROSTER_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // The release key when the environment names one (CI secrets);
            // otherwise the debug key, so a release build always installs.
            signingConfig = signingConfigs.getByName(if (keystorePath != null) "release" else "debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    // The third-party notices (scripts/licenses.mjs notices-android), shown
    // from About; scripts/build-android.sh writes them before Gradle runs.
    sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("generated/notices"))

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

// Versions are spelled out rather than taken from the Compose BOM so the
// licence check (scripts/licenses.mjs, which reads these lines) sees every
// shipped artifact.
dependencies {
    implementation(project(":core"))

    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.activity:activity-ktx:1.10.1")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.ui:ui:1.8.3")
    implementation("androidx.compose.foundation:foundation:1.8.3")
    implementation("androidx.compose.material3:material3:1.3.2")
    implementation("androidx.navigation:navigation-compose:2.9.0")

    testImplementation("junit:junit:4.13.2")
    // Android's org.json is a stub under JVM unit tests; the real one stands in.
    testImplementation("org.json:json:20250517")

    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:rules:1.6.1")
}
