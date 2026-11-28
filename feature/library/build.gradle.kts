plugins {
    alias(libs.plugins.saveshelf.android.library)
    alias(libs.plugins.saveshelf.android.compose)
    alias(libs.plugins.saveshelf.android.hilt)
}

android {
    namespace = "ua.jenchen.saveshelf.feature.library"
}

dependencies {
    implementation(projects.data.saves)
    implementation(projects.data.sync)
    implementation(projects.data.cloud)
    implementation(projects.data.art)
    implementation(libs.coil.compose)
    implementation(libs.zxing.core)
    implementation(libs.coil.network.okhttp)
    implementation(projects.data.emulators)
    implementation(projects.core.files)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
    implementation(libs.androidx.compose.material.icons.extended)

    testImplementation(projects.core.testing)
    testImplementation(libs.turbine)
}
