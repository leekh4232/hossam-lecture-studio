plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "kr.hossam.lecturestudio.android.core.ui"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }
    defaultConfig {
        minSdk = 29
    }
    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(project(":core:model"))
    api(platform(libs.compose.bom))
    api(libs.compose.material3)
    // Share의 FileProvider
    implementation(libs.activity.compose)
}
