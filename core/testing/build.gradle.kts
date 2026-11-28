plugins {
    alias(libs.plugins.saveshelf.android.library)
}

android {
    namespace = "ua.jenchen.saveshelf.core.testing"
}

// Test doubles shared by unit tests of other modules (testImplementation(projects.core.testing)).
dependencies {
    api(projects.core.files)
    api(projects.core.sync)
    api(libs.kotlinx.coroutines.test)
    api(libs.junit)
}
