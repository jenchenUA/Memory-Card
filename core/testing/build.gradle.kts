plugins {
    alias(libs.plugins.saveshelf.android.library)
}

android {
    namespace = "com.example.gamesaveshelf.core.testing"
}

// Test doubles shared by unit tests of other modules (testImplementation(projects.core.testing)).
dependencies {
    api(projects.core.files)
    api(libs.kotlinx.coroutines.test)
    api(libs.junit)
}
