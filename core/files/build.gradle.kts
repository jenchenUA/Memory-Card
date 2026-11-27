plugins {
    alias(libs.plugins.saveshelf.android.library)
    alias(libs.plugins.saveshelf.android.hilt)
}

android {
    namespace = "ua.jenchen.saveshelf.core.files"
}

dependencies {
    api(projects.core.model)
    api(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.core.ktx)
}
