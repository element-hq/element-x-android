/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2024, 2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */
plugins {
    id("io.element.android-library")
}

android {
    namespace = "io.element.android.libraries.pushproviders.test"
}

dependencies {
    implementation(projects.libraries.matrix.api)
    implementation(projects.libraries.pushproviders.api)
    implementation(projects.tests.testutils)
    implementation(libs.coroutines.core)
}
