plugins {
    alias(libs.plugins.saveshelf.jvm.library)
    alias(libs.plugins.kotlin.serialization)
}

// Pure sync logic (design §6, §7): cloud contract, version graph, L/B/R decisions. No Android.
dependencies {
    api(projects.core.model)
    api(libs.kotlinx.coroutines.core)
    testImplementation(libs.kotlinx.coroutines.test)
}
