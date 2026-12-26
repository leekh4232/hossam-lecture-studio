plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "kr.hossam.lecturestudio.android.engine.pdf"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }
    defaultConfig {
        minSdk = 29
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        consumerProguardFiles("consumer-rules.pro")
    }
}

dependencies {
    // PdfEngine이 :engine:api의 DocumentEngine을 공개 형태로 구현하므로 api로 내보냄
    api(project(":engine:api"))
    implementation(libs.mupdf.fitz)
    implementation(libs.kotlinx.coroutines.core)

    testImplementation(libs.junit)
    // MuPDF의 네이티브 라이브러리가 있어야 하는 시험. 자동 빌드에서는 돌지 않음
    androidTestImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.runner)
}
