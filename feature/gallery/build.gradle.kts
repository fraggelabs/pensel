plugins {
    alias(libs.plugins.pensel.android.library)
    alias(libs.plugins.pensel.android.compose)
}

android {
    namespace = "app.pensel.feature.gallery"
}

dependencies {
    implementation(projects.core.designsystem)
    implementation(projects.core.model)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
}
