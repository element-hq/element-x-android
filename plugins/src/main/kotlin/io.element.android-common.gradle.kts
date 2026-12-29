/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

/**
 * This will generate the plugin "io.element.android-common", applied to every project of the build, including the root one.
 *
 * It replaces the `allprojects {}` and `subprojects {}` blocks the root build script used to have: with Gradle project isolation, a
 * project can not configure another one, so each project has to apply this plugin itself. The other convention plugins already apply
 * it, so only the projects not using them have to apply it explicitly.
 */
import extension.configureCommonQualityChecks
import extension.configureCompileOptions
import extension.configureScreenshots
import extension.configureTests

plugins {
    id("dev.detekt")
    id("org.jlleitschuh.gradle.ktlint")
    id("org.owasp.dependencycheck")
}

// The NVD API key is needed to download the vulnerability data. It is provided by the CI, see .github/workflows/nightlyReports.yml.
// It can be requested at https://nvd.nist.gov/developers/request-an-api-key to run `./gradlew :app:dependencyCheckAnalyze` locally.
dependencyCheck {
    nvd {
        apiKey = providers.environmentVariable("NVD_API_KEY")
    }
    // Only check what is shipped to the users: the release runtime classpaths of the application, which include all the
    // modules it depends on, so only `:app:dependencyCheckAnalyze` has to be run. The other configurations contain the build
    // tooling (Kotlin compiler, detekt, lint, etc.) and the test dependencies, which are not part of the APK.
    // Note: `dependencyCheckAggregate` can not be used: Gradle does not allow a task of the root project to resolve the
    // configurations of another project.
    scanConfigurations = listOf("gplayReleaseRuntimeClasspath", "fdroidReleaseRuntimeClasspath")
    suppressionFile = isolated.rootProject.projectDirectory.file("tools/dependencycheck/suppressions.xml").asFile.absolutePath
}

configureCommonQualityChecks()
configureCompileOptions()
configureTests()
configureScreenshots()
