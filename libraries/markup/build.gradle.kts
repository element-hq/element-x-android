/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */
plugins {
    id("io.element.android-compose-library")
}

android {
    namespace = "io.element.android.libraries.markup"
}

dependencies {
    implementation(libs.telephoto.zoomableimage)

    implementation(projects.libraries.designsystem)

    testImplementation(libs.test.junit)
    testImplementation(libs.test.truth)
}
