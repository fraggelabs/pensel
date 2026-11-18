plugins {
    alias(libs.plugins.pensel.android.library)
    alias(libs.plugins.pensel.android.compose)
}

android {
    namespace = "app.pensel.core.engine"
}

dependencies {
    api(projects.core.model)
    // Ink is ONLY referenced from this module (see plan B2).
    api(libs.ink.authoring)
    api(libs.ink.authoring.compose)
    api(libs.ink.brush)
    api(libs.ink.brush.compose)
    api(libs.ink.geometry)
    api(libs.ink.geometry.compose)
    api(libs.ink.nativeloader)
    api(libs.ink.rendering)
    api(libs.ink.storage)
    api(libs.ink.strokes)
    implementation(libs.androidx.input.motionprediction)
    implementation(libs.androidx.core.ktx)
    implementation(libs.compose.foundation)
}
