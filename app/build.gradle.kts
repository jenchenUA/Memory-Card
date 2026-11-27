plugins {
    alias(libs.plugins.saveshelf.android.application)
    alias(libs.plugins.saveshelf.android.compose)
    alias(libs.plugins.saveshelf.android.hilt)
}

android {
    namespace = "com.example.gamesaveshelf"

    defaultConfig {
        applicationId = "com.example.gamesaveshelf"
        versionCode = 1
        versionName = "0.1.0"
    }

    buildFeatures {
        buildConfig = true
    }

    // play: лише SAF (без MANAGE_EXTERNAL_STORAGE) — придатно для Google Play.
    // sideload: + доступ до всіх файлів — для sideload / F-Droid і для spike-вимірювань.
    flavorDimensions += "distribution"
    productFlavors {
        create("play") {
            dimension = "distribution"
        }
        create("sideload") {
            dimension = "distribution"
            applicationIdSuffix = ".sideload"
            versionNameSuffix = "-sideload"
        }
    }

    buildTypes {
        release {
            optimization {
                enable = true
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
            }
        }
    }
}

dependencies {
    implementation(projects.core.model)
    implementation(projects.core.files)
    implementation(projects.data.emulators)
    implementation(projects.feature.spike)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)

    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
}
