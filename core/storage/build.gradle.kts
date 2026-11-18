plugins {
    alias(libs.plugins.pensel.android.library)
    alias(libs.plugins.ksp)
}

android {
    namespace = "app.pensel.core.storage"
}

dependencies {
    api(projects.core.model)
    implementation(libs.room.runtime)
    implementation(libs.sqlite.bundled)
    ksp(libs.room.compiler)
    implementation(libs.datastore.preferences)
    implementation(libs.kotlinx.coroutines.android)
}
