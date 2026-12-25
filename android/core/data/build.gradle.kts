plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.ksp)
}

android {
    namespace = "kr.hossam.lecturestudio.android.core.data"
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
    // open이 :core:model의 Outcome을 돌려주므로 api로 내보냄
    api(project(":core:model"))
    implementation(libs.room.runtime)
    implementation(libs.datastore.preferences)
    implementation(libs.kotlinx.serialization.json)
    ksp(libs.room.compiler)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
}
