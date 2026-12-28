/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.rageshake.impl.bugreport

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import com.google.common.truth.Truth.assertThat
import io.element.android.features.rageshake.api.reporter.BugReporter
import io.element.android.features.rageshake.impl.crash.A_CRASH_DATA
import io.element.android.features.rageshake.impl.crash.CrashDataStore
import io.element.android.features.rageshake.impl.crash.FakeCrashDataStore
import io.element.android.features.rageshake.impl.reporter.CanIncludeLogsProvider
import io.element.android.features.rageshake.impl.screenshot.A_SCREENSHOT_URI
import io.element.android.features.rageshake.impl.screenshot.FakeScreenshotHolder
import io.element.android.features.rageshake.impl.screenshot.ScreenshotHolder
import io.element.android.libraries.architecture.AsyncAction
import io.element.android.libraries.matrix.test.A_FAILURE_REASON
import io.element.android.tests.testutils.WarmUpRule
import io.element.android.tests.testutils.consumeItemsUntilPredicate
import io.element.android.tests.testutils.test
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test

const val A_SHORT_DESCRIPTION = "bug!"
const val A_LONG_DESCRIPTION = "I have seen a bug!"

class BugReportPresenterTest {
    @get:Rule
    val warmUpRule = WarmUpRule()

    @Test
    fun `present - initial state`() = runTest {
        val presenter = createPresenter()
        presenter.test {
            // Skip the item emitted before canIncludeLogs is known
            skipItems(1)
            val initialState = awaitItem()
            assertThat(initialState.hasCrashLogs).isFalse()
            assertThat(initialState.canIncludeLogs).isTrue()
            assertThat(initialState.formState).isEqualTo(BugReportFormState.Default)
            assertThat(initialState.description.text.toString()).isEmpty()
            assertThat(initialState.ghIssueNumber.text.toString()).isEmpty()
            assertThat(initialState.sending).isEqualTo(AsyncAction.Uninitialized)
            assertThat(initialState.screenshotUri).isNull()
            assertThat(initialState.sendingProgress).isEqualTo(0f)
            assertThat(initialState.submitEnabled).isTrue()
        }
    }

    @Test
    fun `present - set description`() = runTest {
        val presenter = createPresenter()
        presenter.test {
            // Skip the item emitted before canIncludeLogs is known
            skipItems(1)
            val initialState = awaitItem()
            initialState.description.setTextAndPlaceCursorAtEnd(A_SHORT_DESCRIPTION)
            assertThat(initialState.description.text.toString()).isEqualTo(A_SHORT_DESCRIPTION)
            assertThat(initialState.submitEnabled).isTrue()
            initialState.description.setTextAndPlaceCursorAtEnd(A_LONG_DESCRIPTION)
            assertThat(initialState.description.text.toString()).isEqualTo(A_LONG_DESCRIPTION)
            assertThat(initialState.submitEnabled).isTrue()
        }
    }

    @Test
    fun `present - can contact`() = runTest {
        val presenter = createPresenter()
        presenter.test {
            // Skip the item emitted before canIncludeLogs is known
            skipItems(1)
            val initialState = awaitItem()
            initialState.eventSink.invoke(BugReportEvent.SetCanContact(true))
            assertThat(awaitItem().formState).isEqualTo(BugReportFormState.Default.copy(canContact = true))
            initialState.eventSink.invoke(BugReportEvent.SetCanContact(false))
            assertThat(awaitItem().formState).isEqualTo(BugReportFormState.Default.copy(canContact = false))
        }
    }

    @Test
    fun `present - send logs`() = runTest {
        val presenter = createPresenter()
        presenter.test {
            // Skip the item emitted before canIncludeLogs is known
            skipItems(1)
            val initialState = awaitItem()
            // Since this is true by default, start by disabling
            initialState.eventSink.invoke(BugReportEvent.SetSendLog(false))
            assertThat(awaitItem().formState).isEqualTo(BugReportFormState.Default.copy(sendLogs = false))
            initialState.eventSink.invoke(BugReportEvent.SetSendLog(true))
            assertThat(awaitItem().formState).isEqualTo(BugReportFormState.Default.copy(sendLogs = true))
        }
    }

    @Test
    fun `present - send screenshot`() = runTest {
        val presenter = createPresenter()
        presenter.test {
            // Skip the item emitted before canIncludeLogs is known
            skipItems(1)
            val initialState = awaitItem()
            initialState.eventSink.invoke(BugReportEvent.SetSendScreenshot(true))
            assertThat(awaitItem().formState).isEqualTo(BugReportFormState.Default.copy(sendScreenshot = true))
            initialState.eventSink.invoke(BugReportEvent.SetSendScreenshot(false))
            assertThat(awaitItem().formState).isEqualTo(BugReportFormState.Default.copy(sendScreenshot = false))
        }
    }

    @Test
    fun `present - send notification settings`() = runTest {
        val presenter = createPresenter()
        presenter.test {
            // Skip the item emitted before canIncludeLogs is known
            skipItems(1)
            val initialState = awaitItem()
            initialState.eventSink.invoke(BugReportEvent.SetSendPushRules(true))
            assertThat(awaitItem().formState).isEqualTo(BugReportFormState.Default.copy(sendPushRules = true))
            initialState.eventSink.invoke(BugReportEvent.SetSendPushRules(false))
            assertThat(awaitItem().formState).isEqualTo(BugReportFormState.Default.copy(sendPushRules = false))
        }
    }

    @Test
    fun `present - set GitHub issue number allows sending with a short description`() = runTest {
        val presenter = createPresenter()
        presenter.test {
            // Skip the item emitted before canIncludeLogs is known
            skipItems(1)
            val initialState = awaitItem()
            initialState.description.setTextAndPlaceCursorAtEnd(A_SHORT_DESCRIPTION)
            initialState.ghIssueNumber.setTextAndPlaceCursorAtEnd("1")
            initialState.eventSink.invoke(BugReportEvent.SendBugReport)
            assertThat(awaitItem().sending).isEqualTo(AsyncAction.Loading)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `toGhIssueNumber parses valid GitHub issue numbers only`() {
        assertThat("".toGhIssueNumber()).isNull()
        assertThat("abc".toGhIssueNumber()).isNull()
        assertThat("0".toGhIssueNumber()).isNull()
        assertThat("1".toGhIssueNumber()).isEqualTo(1)
        assertThat("99999".toGhIssueNumber()).isEqualTo(99_999)
        assertThat("100000".toGhIssueNumber()).isNull()
    }

    @Test
    fun `present - reset all`() = runTest {
        val presenter = createPresenter(
            crashDataStore = FakeCrashDataStore(crashData = A_CRASH_DATA, appHasCrashed = true),
            screenshotHolder = FakeScreenshotHolder(screenshotUri = A_SCREENSHOT_URI),
        )
        presenter.test {
            skipItems(1)
            val initialState = awaitItem()
            assertThat(initialState.hasCrashLogs).isTrue()
            assertThat(initialState.screenshotUri).isEqualTo(A_SCREENSHOT_URI)
            initialState.eventSink.invoke(BugReportEvent.ResetAll)
            val resetState = awaitItem()
            assertThat(resetState.hasCrashLogs).isFalse()
            // TODO Make it live assertThat(resetState.screenshotUri).isNull()
        }
    }

    @Test
    fun `present - send success`() = runTest {
        val presenter = createPresenter(
            FakeBugReporter(mode = FakeBugReporter.Mode.Success),
            FakeCrashDataStore(crashData = A_CRASH_DATA, appHasCrashed = true),
            FakeScreenshotHolder(screenshotUri = A_SCREENSHOT_URI),
        )
        presenter.test {
            val initialState = awaitItem()
            initialState.description.setTextAndPlaceCursorAtEnd(A_LONG_DESCRIPTION)
            initialState.eventSink.invoke(BugReportEvent.SendBugReport)
            skipItems(1)
            val progressState = awaitItem()
            assertThat(progressState.sending).isEqualTo(AsyncAction.Loading)
            assertThat(progressState.sendingProgress).isEqualTo(0f)
            assertThat(progressState.submitEnabled).isFalse()
            assertThat(awaitItem().sendingProgress).isEqualTo(0.5f)
            assertThat(awaitItem().sendingProgress).isEqualTo(1f)
            skipItems(1)
            assertThat(awaitItem().sending).isEqualTo(AsyncAction.Success(Unit))
        }
    }

    @Test
    fun `present - send failure`() = runTest {
        val presenter = createPresenter(
            FakeBugReporter(mode = FakeBugReporter.Mode.Failure),
            FakeCrashDataStore(crashData = A_CRASH_DATA, appHasCrashed = true),
            FakeScreenshotHolder(screenshotUri = A_SCREENSHOT_URI),
        )
        presenter.test {
            val initialState = awaitItem()
            initialState.description.setTextAndPlaceCursorAtEnd(A_LONG_DESCRIPTION)
            initialState.eventSink.invoke(BugReportEvent.SendBugReport)
            skipItems(1)
            val progressState = awaitItem()
            assertThat(progressState.sending).isEqualTo(AsyncAction.Loading)
            assertThat(progressState.sendingProgress).isEqualTo(0f)
            assertThat(awaitItem().sendingProgress).isEqualTo(0.5f)
            // Failure
            assertThat(awaitItem().sendingProgress).isEqualTo(0f)
            assertThat((awaitItem().sending as AsyncAction.Failure).error.message).isEqualTo(A_FAILURE_REASON)
            // Reset failure
            initialState.eventSink.invoke(BugReportEvent.ClearError)
            val lastItem = awaitItem()
            assertThat(lastItem.sendingProgress).isEqualTo(0f)
            assertThat(lastItem.sending).isInstanceOf(AsyncAction.Uninitialized::class.java)
        }
    }

    @Test
    fun `present - send failure description too short`() = runTest {
        val presenter = createPresenter()
        presenter.test {
            // Skip the item emitted before canIncludeLogs is known
            skipItems(1)
            val initialState = awaitItem()
            initialState.description.setTextAndPlaceCursorAtEnd(A_SHORT_DESCRIPTION)
            initialState.eventSink.invoke(BugReportEvent.SendBugReport)
            val errorState = awaitItem()
            assertThat(errorState.sending).isEqualTo(AsyncAction.Failure(BugReportFormError.DescriptionTooShort))
            // Reset failure
            initialState.eventSink.invoke(BugReportEvent.ClearError)
            val lastItem = awaitItem()
            assertThat(lastItem.sending).isInstanceOf(AsyncAction.Uninitialized::class.java)
        }
    }

    @Test
    fun `present - send cancel`() = runTest {
        val presenter = createPresenter(
            FakeBugReporter(mode = FakeBugReporter.Mode.Cancel),
            FakeCrashDataStore(crashData = A_CRASH_DATA, appHasCrashed = true),
            FakeScreenshotHolder(screenshotUri = A_SCREENSHOT_URI),
        )
        presenter.test {
            val initialState = awaitItem()
            initialState.description.setTextAndPlaceCursorAtEnd(A_LONG_DESCRIPTION)
            initialState.eventSink.invoke(BugReportEvent.SendBugReport)
            skipItems(1)
            val progressState = awaitItem()
            assertThat(progressState.sending).isEqualTo(AsyncAction.Loading)
            assertThat(progressState.sendingProgress).isEqualTo(0f)
            assertThat(awaitItem().sendingProgress).isEqualTo(0.5f)
            // Cancelled
            assertThat(awaitItem().sendingProgress).isEqualTo(0f)
            assertThat(awaitItem().sending).isEqualTo(AsyncAction.Uninitialized)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `present - logs are not sent when they cannot be included`() = runTest {
        var sentWithDevicesLogs: Boolean? = null
        var sentWithCrashLogs: Boolean? = null
        val presenter = createPresenter(
            bugReporter = FakeBugReporter(
                onSendBugReport = { withDevicesLogs, withCrashLogs ->
                    sentWithDevicesLogs = withDevicesLogs
                    sentWithCrashLogs = withCrashLogs
                },
            ),
            crashDataStore = FakeCrashDataStore(crashData = A_CRASH_DATA, appHasCrashed = true),
            canIncludeLogsProvider = { flowOf(false) },
        )
        presenter.test {
            val initialState = consumeItemsUntilPredicate { it.hasCrashLogs }.last()
            assertThat(initialState.canIncludeLogs).isFalse()
            assertThat(initialState.formState.sendLogs).isTrue()
            initialState.description.setTextAndPlaceCursorAtEnd(A_LONG_DESCRIPTION)
            initialState.eventSink.invoke(BugReportEvent.SendBugReport)
            cancelAndIgnoreRemainingEvents()
        }
        advanceUntilIdle()
        assertThat(sentWithDevicesLogs).isFalse()
        assertThat(sentWithCrashLogs).isFalse()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `present - logs are sent when they can be included`() = runTest {
        var sentWithDevicesLogs: Boolean? = null
        var sentWithCrashLogs: Boolean? = null
        val presenter = createPresenter(
            bugReporter = FakeBugReporter(
                onSendBugReport = { withDevicesLogs, withCrashLogs ->
                    sentWithDevicesLogs = withDevicesLogs
                    sentWithCrashLogs = withCrashLogs
                },
            ),
            crashDataStore = FakeCrashDataStore(crashData = A_CRASH_DATA, appHasCrashed = true),
        )
        presenter.test {
            val initialState = consumeItemsUntilPredicate { it.hasCrashLogs && it.canIncludeLogs }.last()
            initialState.description.setTextAndPlaceCursorAtEnd(A_LONG_DESCRIPTION)
            initialState.eventSink.invoke(BugReportEvent.SendBugReport)
            cancelAndIgnoreRemainingEvents()
        }
        advanceUntilIdle()
        assertThat(sentWithDevicesLogs).isTrue()
        assertThat(sentWithCrashLogs).isTrue()
    }
}

internal fun TestScope.createPresenter(
    bugReporter: BugReporter = FakeBugReporter(),
    crashDataStore: CrashDataStore = FakeCrashDataStore(),
    screenshotHolder: ScreenshotHolder = FakeScreenshotHolder(),
    canIncludeLogsProvider: CanIncludeLogsProvider = CanIncludeLogsProvider { flowOf(true) },
) = BugReportPresenter(
    bugReporter = bugReporter,
    crashDataStore = crashDataStore,
    screenshotHolder = screenshotHolder,
    canIncludeLogsProvider = canIncludeLogsProvider,
    appCoroutineScope = this,
)
