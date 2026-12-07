import java.util.Properties

plugins {
    alias(libs.plugins.pensel.android.application)
    alias(libs.plugins.pensel.android.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "app.pensel"
    defaultConfig {
        applicationId = "app.pensel"
        versionCode = 1
        versionName = "1.0.0"
    }
    // Optional local signing key read from keystore.properties in the project root, which is never committed.
    // Without it (CI, F-Droid buildserver, other machines) release builds are unsigned.
    val keystore = rootProject.file("keystore.properties").takeIf { it.isFile }?.let { file ->
        Properties().apply { file.inputStream().use(::load) }
    }
    signingConfigs {
        if (keystore != null) create("release") {
            storeFile = file(keystore.getProperty("storeFile"))
            storePassword = keystore.getProperty("storePassword")
            keyAlias = keystore.getProperty("keyAlias")
            keyPassword = keystore.getProperty("keyPassword")
        }
    }
    buildTypes {
        release {
            if (keystore != null) signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        // Release-like (R8, not debuggable) but debug-signed, with the canvas measurement HUD: for performance
        // numbers on device. Library modules fall back to their release variant.
        create("benchmark") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
            applicationIdSuffix = ".benchmark"
        }
        // Like benchmark but not minified (class names must be real for the baseline profile) and in its own
        // package, so the generator never runs against the user's drawings. See :baselineprofile.
        create("profiling") {
            initWith(getByName("benchmark"))
            isMinifyEnabled = false
            isShrinkResources = false
            applicationIdSuffix = ".profiling"
        }
    }
    buildFeatures {
        buildConfig = true
    }
    androidResources {
        generateLocaleConfig = true
    }
    dependenciesInfo {
        // Required for F-Droid (decision 0012): omits Google Play's encrypted dependency metadata block.
        includeInApk = false
        includeInBundle = false
    }
}

dependencies {
    implementation(projects.core.designsystem)
    implementation(projects.core.model)
    implementation(projects.core.engine)
    implementation(projects.core.storage)
    implementation(projects.feature.gallery)
    implementation(projects.feature.canvas)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.profileinstaller)
    implementation(libs.kotlinx.serialization.json)
}
