import config.BuildTimeConfig
import extension.buildConfigFieldBoolean

/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

plugins {
    id("io.element.android-library")
}

android {
    namespace = "io.element.android.libraries.featureflag.api"

    buildFeatures {
        buildConfig = true
    }

    defaultConfig {
        buildConfigFieldBoolean(
            name = "MATRIX_SCHEME_LINKS_ENABLED",
            value = BuildTimeConfig.MATRIX_SCHEME_LINKS_ENABLED,
        )
    }
}

dependencies {
    implementation(projects.libraries.core)
    implementation(libs.coroutines.core)
}
