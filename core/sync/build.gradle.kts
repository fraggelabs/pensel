plugins {
    alias(libs.plugins.pensel.android.library)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "app.pensel.core.sync"
}

dependencies {
    api(projects.core.storage)
    implementation(libs.play.services.auth)
    implementation(libs.androidx.work.runtime)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    testImplementation(libs.kotlinx.coroutines.test)
}
