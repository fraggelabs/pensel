// Generates the baseline profile (plan phase 7): drives the app through start, gallery, canvas, panels and drawing
// with UiAutomator and records which code runs. Run on a device:
//   ./gradlew :baselineprofile:connectedProfilingAndroidTest
// then copy the *-baseline-prof.txt from build/outputs/connected_android_test_additional_output to
// app/src/main/baseline-prof.txt (see docs/decisions/0008).
plugins {
    alias(libs.plugins.android.test)
}

android {
    namespace = "app.pensel.baselineprofile"
    compileSdk = libs.versions.compileSdk.get().toInt()
    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildTypes {
        // Matches the app's "profiling" build type.
        create("profiling") {
            isDebuggable = true
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("debug")
        }
    }
    targetProjectPath = ":app"
    // The generator stops and restarts the app, so it must run in its own process.
    experimentalProperties["android.experimental.self-instrumenting"] = true
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(libs.androidx.test.ext.junit)
    implementation(libs.androidx.test.runner)
    implementation(libs.androidx.uiautomator)
    implementation(libs.androidx.benchmark.macro.junit4)
}

// Only the profiling variant: a debug variant would install over app.pensel (the user's own drawings).
androidComponents {
    beforeVariants(selector().withBuildType("debug")) { it.enable = false }
}
