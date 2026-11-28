plugins {
    alias(libs.plugins.saveshelf.android.library)
    alias(libs.plugins.saveshelf.android.hilt)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "ua.jenchen.saveshelf.data.sync"
}

// SyncEngine (design §7): executes core:sync decisions against local files, backups and a CloudProvider.
dependencies {
    api(projects.core.sync)
    api(projects.core.files)
    api(projects.data.saves)
    implementation(projects.core.database)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(projects.core.testing)
}
