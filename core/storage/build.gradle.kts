plugins {
    alias(libs.plugins.pensel.android.library)
}

android {
    namespace = "app.pensel.core.storage"
}

dependencies {
    api(projects.core.model)
    implementation(libs.datastore.preferences)
    implementation(libs.kotlinx.coroutines.android)
    androidTestImplementation(libs.kotlinx.coroutines.test)
}
