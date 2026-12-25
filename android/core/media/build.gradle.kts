plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "kr.hossam.lecturestudio.android.core.media"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }
    defaultConfig {
        minSdk = 29
    }
}

dependencies {
    testImplementation(libs.junit)
}
