import extension.setupKover

plugins {
    id("io.element.android-common")
    id("org.jetbrains.kotlinx.kover") apply false
}

setupKover()
