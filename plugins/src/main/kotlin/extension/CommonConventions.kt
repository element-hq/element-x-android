/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package extension

import dev.detekt.gradle.Detekt
import dev.detekt.gradle.DetektCreateBaselineTask
import dev.detekt.gradle.extensions.DetektExtension
import org.gradle.accessors.dm.LibrariesForLibs
import org.gradle.api.Project
import org.gradle.api.tasks.SourceTask
import org.gradle.api.tasks.testing.Test
import org.gradle.kotlin.dsl.assign
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.the
import org.gradle.kotlin.dsl.withType
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile
import org.jlleitschuh.gradle.ktlint.KtlintExtension
import org.jlleitschuh.gradle.ktlint.reporter.ReporterType
import java.io.File

/**
 * The detekt tasks with type resolution (e.g. `detektDebug`) also analyse the generated sources (SQLDelight, KSP, etc.)
 * which are under the build directory of the module. Exclude them, we do not control this code.
 */
private fun SourceTask.excludeGeneratedSources(buildDir: File) {
    val buildDirPrefix = buildDir.absolutePath + File.separator
    exclude { it.file.absolutePath.startsWith(buildDirPrefix) }
}

/**
 * Configure detekt, ktlint and the `runQualityChecks` task of the project.
 */
fun Project.configureCommonQualityChecks() {
    val catalog = the<LibrariesForLibs>()

    // Detekt
    extensions.configure<DetektExtension> {
        // preconfigure defaults
        buildUponDefaultConfig = true
        // Note: do not set `allRules = true`. With detekt 1.x it had no effect on the rules disabled by default, but
        // with detekt 2.x it really enables all the rules. Rules are enabled explicitly in detekt.yml instead.
        // point to your custom config defining rules to run, overwriting default behavior
        config.from(isolated.rootProject.projectDirectory.file("tools/detekt/detekt.yml"))
    }
    dependencies.add("detektPlugins", catalog.detekt.compose.rules)
    dependencies.add("detektPlugins", dependencies.project(mapOf("path" to ":tests:detekt-rules")))

    tasks.withType<Detekt>().configureEach {
        exclude("io/element/android/tests/konsist/failures/**")

        // This file comes from another project and we want to keep it as close to the original as possible
        exclude("org/rustls/platformverifier/**")

        excludeGeneratedSources(layout.buildDirectory.get().asFile)
    }
    tasks.withType<DetektCreateBaselineTask>().configureEach {
        excludeGeneratedSources(layout.buildDirectory.get().asFile)
    }

    // The `detekt` task does not use type resolution, so the rules requiring it are silently skipped.
    // `detektFull` runs detekt with type resolution, on a single variant to limit the compilation work.
    val detektFull = tasks.register("detektFull") {
        group = "verification"
        description = "Run detekt analysis with type resolution on the debug variant, including the unit tests."
    }

    // The unit test component is not created for modules without unit tests (see `configureTestComponents`),
    // so only depend on the detekt tasks which exist.
    fun dependOnDetektTasks(vararg names: String) {
        detektFull.configure { dependsOn(tasks.named { it in names }) }
    }
    pluginManager.withPlugin("com.android.application") {
        dependOnDetektTasks("detektGplayDebug", "detektGplayDebugUnitTest")
    }
    pluginManager.withPlugin("com.android.library") {
        dependOnDetektTasks("detektDebug", "detektDebugUnitTest")
    }
    pluginManager.withPlugin("org.jetbrains.kotlin.jvm") {
        dependOnDetektTasks("detektMain", "detektTest")
    }

    // KtLint
    // See https://github.com/JLLeitschuh/ktlint-gradle#configuration
    extensions.configure<KtlintExtension> {
        version = catalog.versions.ktlint.get()
        android = true
        ignoreFailures = false
        enableExperimentalRules = true
        // display the corresponding rule
        verbose = true
        reporters {
            reporter(ReporterType.PLAIN)
            // To have XML report for the CI to annotate the PR, see .github/workflows/quality.yml
            reporter(ReporterType.CHECKSTYLE)
        }
        val generatedPath = "${layout.buildDirectory.asFile.get()}/generated/"
        filter {
            exclude { element -> element.file.path.contains(generatedPath) }
            exclude("io/element/android/tests/konsist/failures/**")

            // This file comes from another project and we want to keep it as close to the original as possible
            exclude("**/SafeChildrenTransitionScope.kt")

            // This file comes from another project and we want to keep it as close to the original as possible
            exclude("org/rustls/platformverifier/**")
        }
    }

    // `./gradlew runQualityChecks` runs the task with this name in every project. The root project registers its own version of it.
    if (path != ":") {
        tasks.register("runQualityChecks") {
            group = "verification"
            description = "Run the quality checks of this project."
            dependsOn(tasks.named { it == "lintDebug" || it == "detektFull" || it == "ktlintCheck" })
        }
    }
}

/**
 * Configure the options of the Kotlin compilation tasks.
 */
fun Project.configureCompileOptions() {
    val allWarningsAsErrors = providers.gradleProperty("allWarningsAsErrors").orNull == "true"
    val composeCompilerReports = providers.gradleProperty("composeCompilerReports").orNull == "true"
    val composeCompilerMetrics = providers.gradleProperty("composeCompilerMetrics").orNull == "true"
    val composeCompilerOutputDir = layout.buildDirectory.dir("compose_compiler")
    tasks.withType<KotlinCompile>().configureEach {
        compilerOptions {
            // Warnings are potential errors, so stop ignoring them
            // This is disabled by default, but the CI will enforce this.
            // You can override by passing `-PallWarningsAsErrors=true` in the command line
            // Or add a line with "allWarningsAsErrors=true" in your ~/.gradle/gradle.properties file
            this.allWarningsAsErrors = allWarningsAsErrors

            // Uncomment to suppress Compose Kotlin compiler compatibility warning
//            freeCompilerArgs.addAll(listOf("-P", "plugin:androidx.compose.compiler.plugins.kotlin:suppressKotlinVersionCompatibilityCheck=true"))

            if (composeCompilerReports) {
                freeCompilerArgs.addAll(
                    "-P",
                    "plugin:androidx.compose.compiler.plugins.kotlin:reportsDestination=" + composeCompilerOutputDir.get().asFile.absolutePath,
                )
            }
            if (composeCompilerMetrics) {
                freeCompilerArgs.addAll(
                    "-P",
                    "plugin:androidx.compose.compiler.plugins.kotlin:metricsDestination=" + composeCompilerOutputDir.get().asFile.absolutePath,
                )
            }
        }
    }
}

/**
 * Configure the JVM test tasks, for both the unit tests and the screenshot tests.
 */
fun Project.configureTests() {
    val isScreenshotTest = gradle.startParameter.taskNames.any { it.contains("paparazzi", ignoreCase = true) }
    val allLanguages = providers.gradleProperty("allLanguages").isPresent
    val allLanguagesNoEnglish = providers.gradleProperty("allLanguagesNoEnglish").isPresent
    tasks.withType<Test>().configureEach {
        // Robolectric 4.17 sets up shared memory during application setup, which goes through its
        // FileDescriptor interceptor. That interceptor reaches into `java.io.FileDescriptor` and
        // `jdk.internal.access.SharedSecrets`, both of which are encapsulated since JDK 17.
        jvmArgs(
            "--add-opens=java.base/java.io=ALL-UNNAMED",
            "--add-exports=java.base/jdk.internal.access=ALL-UNNAMED",
        )

        if (isScreenshotTest) {
            // Paparazzi tests benefit from parallelisation, so we can use half the available cores to run them in parallel.
            maxParallelForks = (Runtime.getRuntime().availableProcessors() / 2).coerceAtLeast(1)
            // Increase heap size for screenshot tests
            maxHeapSize = "2g"
            // Record all the languages?
            if (allLanguagesNoEnglish) {
                // Do not record English language
                exclude("ui/*.class")
            } else if (!allLanguages) {
                // Do not record other languages
                exclude("translations/*.class")
            }
        } else {
            // Robolectric and Compose pay a 5 to 30 seconds bootstrap cost per test JVM (instrumenting
            // android-all, then warming up the Compose runtime). That cost is paid once per JVM and then
            // amortised over every test class the JVM runs, so splitting a module across several forks
            // re-pays it for each fork instead of saving time. Keep a single fork per module and let
            // Gradle parallelise by running many modules' test tasks concurrently instead.
            maxParallelForks = 1

            // Increase heap size for screenshot tests
            maxHeapSize = "2g"

            // Disable screenshot tests by default
            exclude("ui/*.class")
            exclude("translations/*.class")
            // The Compound screenshot tests (:libraries:compound) live in a `screenshot` package, which
            // the two patterns above do not match, so they would otherwise run on every plain unit test run.
            // They are verified by the dedicated `verifyPaparazziDebug` task instead.
            exclude("**/screenshot/**")
        }
    }
}

/**
 * Register the tasks managing the recorded screenshots of the projects using Paparazzi.
 */
fun Project.configureScreenshots() {
    pluginManager.withPlugin("app.cash.paparazzi") {
        val snapshotsDir = File(projectDir, "src/test/snapshots")

        // Delete all the screenshots. Not hooked to the record tasks on purpose, see `pruneObsoleteSnapshots`
        // below. Run it by hand (or use Paparazzi's own `cleanRecordPaparazziDebug`) to record from scratch.
        tasks.register("removeOldSnapshots") {
            onlyIf { snapshotsDir.exists() }
            doFirst {
                println("Delete previous screenshots located at $snapshotsDir\n")
                snapshotsDir.deleteRecursively()
            }
        }

        // Delete the screenshots of previews that no longer exist, *after* recording.
        //
        // Wiping the whole snapshots directory before recording used to be how stale screenshots were removed,
        // but it also removes the reference image Paparazzi needs to honour
        // `app.cash.paparazzi.overwriteOnMaxPercentDifference` (see gradle.properties): with no existing file to
        // compare against, every screenshot is rewritten unconditionally, so renderer noise far below the
        // threshold `verifyPaparazziDebug` accepts still rewrites the Git LFS blob of every affected screenshot.
        //
        // Instead, let the record task keep the existing screenshots, then prune the ones belonging to a
        // preview that Paparazzi did not render at all.
        //
        // Pruning per preview, and not per screenshot, is deliberate: a preview that fails to render is absent
        // from the run report in exactly the same way as a preview that was deleted, and LayoutLib does fail to
        // render a preview now and then. Matching whole previews means such
        // a failure leaves the other screenshots of that preview in place, so it cannot silently delete a
        // screenshot that is still in use. The cost is that dropping one value from a PreviewParameterProvider
        // leaves its last screenshot behind, since the preview itself still renders. Run `removeOldSnapshots`
        // and record again to clean those up.
        //
        // The run reports must only describe the latest test execution. Paparazzi declares the report directory
        // as an output of the unit test task but never empties it, so every run adds its reports next to the ones
        // of the previous runs, and a preview that has been renamed or deleted would still be seen as rendered.
        // So the report directory is deleted when the test task starts. When the test task is up-to-date or loaded
        // from the build cache, the existing reports match the current inputs, so they can be used as they are.
        //
        // When recording with `-PallLanguagesNoEnglish`, only the translations screenshots are recorded, and they
        // do not cover all the previews (dark mode and design system previews are skipped), so the run reports
        // cannot tell which English screenshots are obsolete: pruning is skipped in this case.
        //
        // Pruning is also skipped when no screenshots are recorded in the same build, for instance when running
        // `pruneObsoleteSnapshots` alone: the existing reports may describe previews that have changed since.
        val paparazziReportsDir = layout.buildDirectory.dir("reports/paparazzi")
        // Same naming as the Paparazzi plugin: the reports of the variant `debug` are written by `testDebugUnitTest`
        // to `build/reports/paparazzi/debug`.
        val unitTestTaskRegex = "test(.+)UnitTest".toRegex()
        tasks.withType<Test>().configureEach {
            val variantSlug = unitTestTaskRegex.matchEntire(name)?.groupValues?.get(1) ?: return@configureEach
            val variantReportDir = paparazziReportsDir.map { it.dir(variantSlug.replaceFirstChar { char -> char.lowercaseChar() }) }
            doFirst {
                variantReportDir.get().asFile.deleteRecursively()
            }
        }
        val isEnglishRecorded = !hasProperty("allLanguagesNoEnglish")
        val isRecordRequested = gradle.startParameter.taskNames.any { it.contains("recordPaparazzi", ignoreCase = true) }
        val pruneObsoleteSnapshots = tasks.register("pruneObsoleteSnapshots") {
            description = "Delete the recorded screenshots of previews that no longer exist"
            val imagesDir = File(snapshotsDir, "images")
            val reportsDir = File(projectDir, "build/reports/paparazzi")
            onlyIf { imagesDir.exists() }
            onlyIf("English screenshots are not recorded with -PallLanguagesNoEnglish") { isEnglishRecorded }
            onlyIf("Screenshots are only pruned when they are recorded in the same build") { isRecordRequested }
            doLast {
                // One `runs/<runName>.js` per forked test JVM, each holding `window.runs[...] = [ ...snapshots... ];`.
                val runFiles = reportsDir.walkTopDown()
                    .filter { it.isFile && it.extension == "js" && it.parentFile.name == "runs" }
                    .toList()
                check(runFiles.isNotEmpty()) {
                    "No Paparazzi run report found under $reportsDir, so there is no way to tell which " +
                        "screenshots are still in use. Refusing to delete anything."
                }
                // `testName` is serialised as "<package>.<class>#<method>" and the screenshot file is named
                // "<package>_<class>_<method>.png". Only the package and the class are used here, they identify
                // the preview. Do not be tempted to rebuild the whole file name from the method: it has to be
                // normalised exactly as `Snapshot.toFileName` does, which replaces whitespace with the
                // delimiter, so a preview named "List item - Simple" does not read as its own file name.
                val testNameRegex = """"testName"\s*:\s*"(.*)\.([^.]*)#""".toRegex()
                val renderedPreviews = runFiles.flatMap { runFile ->
                    testNameRegex.findAll(runFile.readText()).map { match ->
                        val (packageName, className) = match.destructured
                        // Keep the trailing delimiter, so that `Foo_` does not also match `FooBar_…`.
                        "${packageName}_${className}_"
                    }
                }.toSet()
                check(renderedPreviews.isNotEmpty()) {
                    "Could not read any snapshot name out of the Paparazzi run reports in $reportsDir. " +
                        "The report format has probably changed. Refusing to delete anything."
                }

                val existing = imagesDir.listFiles { file -> file.extension == "png" }.orEmpty()
                val obsolete = existing.filter { file -> renderedPreviews.none { file.name.startsWith(it) } }
                // Deleting a screenshot is a tracked file deletion, and a bad `renderedPreviews` set would wipe
                // thousands of them. Anything beyond a trickle means something is wrong rather than a few
                // deleted previews.
                check(obsolete.size <= existing.size / 10) {
                    "pruneObsoleteSnapshots would delete ${obsolete.size} of ${existing.size} screenshots in " +
                        "$imagesDir, which looks like a bug rather than deleted previews. Refusing to delete " +
                        "anything. If the deletions are expected, run `removeOldSnapshots` and record again."
                }
                obsolete.forEach {
                    println("Delete obsolete screenshot ${it.name}")
                    it.delete()
                }
                println("Pruned ${obsolete.size} obsolete screenshot(s), kept ${existing.size - obsolete.size}.\n")
            }
        }
        tasks.named { it.startsWith("recordPaparazzi") }.configureEach {
            finalizedBy(pruneObsoleteSnapshots)
        }
    }
}
