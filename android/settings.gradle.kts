pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven("https://maven.ghostscript.com") {
            content { includeGroup("com.artifex.mupdf") }
        }
    }
}

rootProject.name = "hossam-lecture-studio-android"

include(
    ":app",
    ":core:model",
    ":core:ui",
    ":core:data",
    ":core:media",
    ":engine:api",
    ":engine:pdf",
    ":engine:lesson",
    ":feature:home",
    ":feature:document",
    ":feature:settings",
    ":feature:explorer",
    ":feature:record",
    ":feature:update",
    ":feature:feedback",
)
