plugins {
    alias(libs.plugins.saveshelf.android.library)
    alias(libs.plugins.saveshelf.android.hilt)
    alias(libs.plugins.room)
}

android {
    namespace = "ua.jenchen.saveshelf.core.database"
}

room {
    // Versioned schemas: needed for migrations once real users have data (Obtainium updates in place).
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    api(projects.core.model)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    api(libs.kotlinx.coroutines.core)
}
