import java.util.Properties

plugins {
    alias(libs.plugins.saveshelf.android.application)
    alias(libs.plugins.saveshelf.android.compose)
    alias(libs.plugins.saveshelf.android.hilt)
}

android {
    namespace = "ua.jenchen.saveshelf"

    // Only the languages the app is translated into, so library strings never mix in a third one.
    // Lint every module from the app, so API-level slips in libraries (NewApi) fail the build too.
    lint {
        checkDependencies = true
    }

    androidResources {
        localeFilters += listOf("en", "uk", "de", "fr", "es", "pt", "it", "pl", "cs", "ro", "be", "ja", "zh")
    }

    defaultConfig {
        applicationId = "ua.jenchen.saveshelf"
        // CI passes these from the git tag (v1.2.3 → 1.2.3 / 10203), see .github/workflows/release.yml.
        // versionName must equal the tag without "v": Obtainium compares them to detect updates.
        versionName = providers.gradleProperty("saveshelf.versionName").getOrElse("0.1.0")
        versionCode = providers.gradleProperty("saveshelf.versionCode").map(String::toInt).getOrElse(1)
    }

    // Release signing: env vars (CI) or keystore.properties in the project root (local, gitignored).
    // Without either, release APKs are left unsigned — never debug-signed.
    val keystoreProps = Properties().apply {
        val f = rootProject.file("keystore.properties")
        if (f.exists()) f.inputStream().use(::load)
    }
    fun signingValue(env: String, prop: String): String? =
        System.getenv(env)?.takeIf { it.isNotBlank() } ?: keystoreProps.getProperty(prop)
    val releaseStoreFile = signingValue("SAVESHELF_KEYSTORE_PATH", "storeFile")
    if (releaseStoreFile != null) {
        signingConfigs.create("release") {
            storeFile = rootProject.file(releaseStoreFile)
            storePassword = signingValue("SAVESHELF_KEYSTORE_PASSWORD", "storePassword")
            keyAlias = signingValue("SAVESHELF_KEY_ALIAS", "keyAlias")
            keyPassword = signingValue("SAVESHELF_KEY_PASSWORD", "keyPassword")
        }
    }

    buildFeatures {
        buildConfig = true
    }

    // sideload — основний канал: GitHub Releases + Obtainium (docs/release.md). + «Доступ до всіх файлів».
    // play — лише SAF, без MANAGE_EXTERNAL_STORAGE; лишається в коді на майбутнє, не публікується.
    flavorDimensions += "distribution"
    productFlavors {
        create("sideload") {
            dimension = "distribution"
            isDefault = true
        }
        create("play") {
            dimension = "distribution"
            applicationIdSuffix = ".play"
            versionNameSuffix = "-play"
        }
    }

    buildTypes {
        debug {
            // Lets a dev build live next to the release installed via Obtainium (different signing keys).
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            signingConfigs.findByName("release")?.let { signingConfig = it }
            // Whole-app R8. A partial packageScope (template default) crashed on start with
            // IllegalAccessError in kotlin.collections — see docs/decisions.md ADR-010.
            optimization {
                enable = true
            }
        }
    }
}

dependencies {
    implementation(projects.core.model)
    implementation(projects.core.files)
    implementation(projects.data.emulators)
    implementation(projects.core.database)
    implementation(projects.data.saves)
    implementation(projects.data.sync)
    implementation(projects.data.cloud)
    implementation(projects.data.art)
    implementation(projects.feature.spike)
    implementation(projects.feature.setup)
    implementation(projects.feature.library)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.work.runtime)

    testImplementation(libs.junit)

    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
}
