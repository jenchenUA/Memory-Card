plugins {
    alias(libs.plugins.saveshelf.android.library)
    alias(libs.plugins.saveshelf.android.hilt)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "ua.jenchen.saveshelf.data.cloud"
}

// Google Drive CloudProvider (design §6): REST v3 over OkHttp, drive.appdata scope.
dependencies {
    api(projects.core.sync)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.play.services.auth)
    implementation(libs.androidx.core.ktx)

    testImplementation(libs.kotlinx.coroutines.test)
}
