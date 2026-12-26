plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "kr.hossam.lecturestudio.android.engine.lesson"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }
    defaultConfig {
        minSdk = 29
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    // LessonOpener가 공개 형태로 DocumentEngine과 DocumentFiles를 받으므로 api로 내보냄
    api(project(":engine:api"))
    api(project(":core:data"))
    implementation(project(":core:media"))
    implementation(project(":core:ui"))
    implementation(libs.kotlinx.coroutines.core)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
}
