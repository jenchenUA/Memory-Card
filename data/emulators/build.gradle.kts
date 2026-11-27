plugins {
    alias(libs.plugins.saveshelf.android.library)
    alias(libs.plugins.saveshelf.android.hilt)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "ua.jenchen.saveshelf.data.emulators"
}

dependencies {
    api(projects.core.model)
    api(projects.core.files)
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(projects.core.testing)
}
