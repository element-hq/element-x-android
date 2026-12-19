plugins {
    id("io.element.android-common")
}

configurations.maybeCreate("default")
artifacts.add("default", file("matrix-rust-sdk.aar"))
