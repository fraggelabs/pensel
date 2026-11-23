plugins {
    alias(libs.plugins.pensel.android.library)
    alias(libs.plugins.pensel.android.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "app.pensel.feature.canvas"
}

dependencies {
    implementation(projects.core.designsystem)
    implementation(projects.core.model)
    implementation(projects.core.engine)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
}
