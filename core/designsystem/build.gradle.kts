plugins {
    alias(libs.plugins.pensel.android.library)
    alias(libs.plugins.pensel.android.compose)
}

android {
    namespace = "app.pensel.core.designsystem"
}

dependencies {
    api(libs.compose.material3)
    api(libs.compose.foundation)
    implementation(libs.androidx.activity.compose)
    api(libs.compose.animation)
    api(libs.compose.material.icons.extended)
    implementation(libs.androidx.core.ktx)
}
