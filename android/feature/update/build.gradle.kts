plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "kr.hossam.lecturestudio.android.feature.update"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }
    defaultConfig {
        minSdk = 29
    }
    buildFeatures {
        compose = true
    }
    testOptions {
        // 시험에서 Intent를 만들 수 있게 함
        unitTests.isReturnDefaultValues = true
    }
}

tasks.withType<Test>().configureEach {
    // 스크립트만 고쳐도 시험을 다시 함
    inputs.file(rootProject.file("tools/make_latest_json.py"))
}

dependencies {
    implementation(project(":core:ui"))
    implementation(project(":core:data"))
    implementation(libs.activity.compose)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.junit)
}
