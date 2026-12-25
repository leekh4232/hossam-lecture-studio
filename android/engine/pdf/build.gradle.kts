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
        consumerProguardFiles("consumer-rules.pro")
    }
}

dependencies {
    // PdfEngine이 :engine:api의 DocumentEngine을 공개 형태로 구현하므로 api로 내보냄
    api(project(":engine:api"))
    implementation(libs.mupdf.fitz)
    implementation(libs.kotlinx.coroutines.core)

    testImplementation(libs.junit)
}
