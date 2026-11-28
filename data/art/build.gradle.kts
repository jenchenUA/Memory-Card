plugins {
    alias(libs.plugins.saveshelf.android.library)
    alias(libs.plugins.saveshelf.android.hilt)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "ua.jenchen.saveshelf.data.art"
}

// Box art (design §9): libretro-thumbnails on GitHub, matched to our games, cached locally only.
dependencies {
    api(projects.core.model)
    implementation(projects.core.database)
    implementation(projects.core.files)
    implementation(projects.data.saves)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.kotlinx.coroutines.test)
}
