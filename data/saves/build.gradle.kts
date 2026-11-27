plugins {
    alias(libs.plugins.saveshelf.android.library)
    alias(libs.plugins.saveshelf.android.hilt)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "ua.jenchen.saveshelf.data.saves"
}

dependencies {
    api(projects.core.model)
    api(projects.core.files)
    implementation(projects.core.database)
    implementation(projects.data.emulators)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(projects.core.testing)
}
