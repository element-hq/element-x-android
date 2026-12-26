plugins {
    kotlin("multiplatform") version libs.versions.kotlin.get()
    alias(libs.plugins.compose.compiler)
    id("com.android.kotlin.multiplatform.library") version libs.versions.android.gradle.plugin.get()
    id("at.quickme.overdub") version "0.1.0-beta.2"
}

group = "at.quickme"
version = "1"

overdub { release = providers.environmentVariable("NIGHTLY_CODE").orElse("local") }

kotlin {
    android {
        namespace = "at.quickme.element"
        compileSdk { version = release(37) { minorApiLevel = 1 } }
        minSdk = 24
    }
    sourceSets.androidMain.dependencies {
        implementation(project.dependencies.platform(libs.androidx.compose.bom))
        implementation("androidx.compose.foundation:foundation")
    }
}
