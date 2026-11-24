plugins {
    alias(libs.plugins.pensel.android.library)
}

android {
    namespace = "app.pensel.core.billing"
}

dependencies {
    api(projects.core.model)
    implementation(libs.play.billing)
    implementation(libs.kotlinx.coroutines.android)
}
