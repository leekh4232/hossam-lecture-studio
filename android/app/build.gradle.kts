import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// 정식 서명. 키와 암호는 저장소 밖에 두고, 이 파일이 없는 곳(GitHub Actions 등)에서는 서명 없이 빌드함
val signingFile = File(System.getProperty("user.home"), ".hossam-lecture-studio-android/signing.properties")

android {
    namespace = "kr.hossam.lecturestudio.android"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }
    defaultConfig {
        applicationId = "kr.hossam.lecturestudio.android"
        minSdk = 29
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
        ndk {
            abiFilters += "arm64-v8a"
        }
    }
    val release =
        if (signingFile.exists()) {
            val values = Properties().apply { signingFile.inputStream().use(::load) }
            signingConfigs.create("release") {
                storeFile = signingFile.resolveSibling(values.getProperty("storeFile"))
                storeType = "pkcs12"
                storePassword = values.getProperty("storePassword")
                keyAlias = values.getProperty("keyAlias")
                keyPassword = values.getProperty("keyPassword")
            }
        } else {
            null
        }
    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = release
        }
    }
    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(project(":core:model"))
    implementation(project(":core:ui"))
    implementation(project(":core:data"))
    implementation(project(":core:media"))
    implementation(project(":engine:api"))
    implementation(project(":engine:pdf"))
    implementation(project(":feature:home"))
    implementation(project(":feature:document"))
    implementation(project(":feature:settings"))
    implementation(project(":feature:explorer"))
    implementation(project(":feature:record"))
    implementation(project(":feature:update"))
    implementation(project(":feature:feedback"))
    implementation(libs.activity.compose)
    implementation(libs.navigation3.runtime)
    implementation(libs.navigation3.ui)
    implementation(libs.lifecycle.viewmodel.navigation3)

    testImplementation(libs.junit)
}
