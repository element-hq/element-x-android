/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.rageshake.impl.bugreport

import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import dev.zacsweers.metro.Inject
import io.element.android.features.rageshake.api.reporter.BugReporter
import io.element.android.features.rageshake.api.reporter.BugReporterListener
import io.element.android.features.rageshake.impl.crash.CrashDataStore
import io.element.android.features.rageshake.impl.reporter.CanIncludeLogsProvider
import io.element.android.features.rageshake.impl.screenshot.ScreenshotHolder
import io.element.android.libraries.architecture.AsyncAction
import io.element.android.libraries.architecture.Presenter
import io.element.android.libraries.di.annotations.AppCoroutineScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@Inject
class BugReportPresenter(
    private val bugReporter: BugReporter,
    private val crashDataStore: CrashDataStore,
    private val screenshotHolder: ScreenshotHolder,
    private val canIncludeLogsProvider: CanIncludeLogsProvider,
    @AppCoroutineScope
    private val appCoroutineScope: CoroutineScope,
) : Presenter<BugReportState> {
    private class BugReporterUploadListener(
        private val sendingProgress: MutableFloatState,
        private val sendingAction: MutableState<AsyncAction<Unit>>
    ) : BugReporterListener {
        override fun onUploadCancelled() {
            sendingProgress.floatValue = 0f
            sendingAction.value = AsyncAction.Uninitialized
        }

        override fun onUploadFailed(reason: String?) {
            sendingProgress.floatValue = 0f
            sendingAction.value = AsyncAction.Failure(Exception(reason))
        }

        override fun onProgress(progress: Int) {
            sendingProgress.floatValue = progress.toFloat() / 100
            sendingAction.value = AsyncAction.Loading
        }

        override fun onUploadSucceed() {
            sendingProgress.floatValue = 0f
            sendingAction.value = AsyncAction.Success(Unit)
        }
    }

    @Composable
    override fun present(): BugReportState {
        val screenshotUri = rememberSaveable {
            mutableStateOf(
                screenshotHolder.getFileUri()
            )
        }
        val crashInfo: String by remember {
            crashDataStore.crashInfo()
        }.collectAsState(initial = "")
        val canIncludeLogs: Boolean by remember {
            canIncludeLogsProvider.canIncludeLogs()
        }.collectAsState(initial = false)

        val sendingProgress = remember {
            mutableFloatStateOf(0f)
        }
        val sendingAction: MutableState<AsyncAction<Unit>> = remember {
            mutableStateOf(AsyncAction.Uninitialized)
        }
        val formState: MutableState<BugReportFormState> = rememberSaveable {
            mutableStateOf(BugReportFormState.Default)
        }
        val description = rememberTextFieldState()
        val ghIssueNumber = rememberTextFieldState()
        val uploadListener = BugReporterUploadListener(sendingProgress, sendingAction)

        fun handleEvent(event: BugReportEvent) {
            when (event) {
                BugReportEvent.SendBugReport -> {
                    val descriptionText = description.text.toString()
                    val ghIssueNumberValue = ghIssueNumber.text.toGhIssueNumber()
                    if (descriptionText.length < 10 && ghIssueNumberValue == null) {
                        sendingAction.value = AsyncAction.Failure(BugReportFormError.DescriptionTooShort)
                    } else {
                        sendingAction.value = AsyncAction.Loading
                        appCoroutineScope.sendBugReport(
                            formState = formState.value,
                            description = descriptionText,
                            ghIssueNumber = ghIssueNumberValue,
                            hasCrashLogs = crashInfo.isNotEmpty(),
                            canIncludeLogs = canIncludeLogs,
                            listener = uploadListener,
                        )
                    }
                }
                BugReportEvent.ResetAll -> appCoroutineScope.resetAll()
                is BugReportEvent.SetCanContact -> updateFormState(formState) {
                    copy(canContact = event.canContact)
                }
                is BugReportEvent.SetSendLog -> updateFormState(formState) {
                    copy(sendLogs = event.sendLog)
                }
                is BugReportEvent.SetSendScreenshot -> updateFormState(formState) {
                    copy(sendScreenshot = event.sendScreenshot)
                }
                is BugReportEvent.SetSendPushRules -> updateFormState(formState) {
                    copy(sendPushRules = event.sendPushRules)
                }
                BugReportEvent.ClearError -> {
                    sendingProgress.floatValue = 0f
                    sendingAction.value = AsyncAction.Uninitialized
                }
            }
        }

        return BugReportState(
            description = description,
            ghIssueNumber = ghIssueNumber,
            hasCrashLogs = crashInfo.isNotEmpty(),
            canIncludeLogs = canIncludeLogs,
            sendingProgress = sendingProgress.floatValue,
            sending = sendingAction.value,
            formState = formState.value,
            screenshotUri = screenshotUri.value,
            eventSink = ::handleEvent,
        )
    }

    private fun updateFormState(formState: MutableState<BugReportFormState>, operation: BugReportFormState.() -> BugReportFormState) {
        formState.value = operation(formState.value)
    }

    private fun CoroutineScope.sendBugReport(
        formState: BugReportFormState,
        description: String,
        ghIssueNumber: Int?,
        hasCrashLogs: Boolean,
        canIncludeLogs: Boolean,
        listener: BugReporterListener,
    ) = launch {
        val withLogs = canIncludeLogs && formState.sendLogs
        bugReporter.sendBugReport(
            withDevicesLogs = withLogs,
            withCrashLogs = hasCrashLogs && withLogs,
            withScreenshot = formState.sendScreenshot,
            problemDescription = description,
            canContact = formState.canContact,
            sendPushRules = formState.sendPushRules,
            ghIssueNumber = ghIssueNumber,
            listener = listener,
        )
    }

    private fun CoroutineScope.resetAll() = launch {
        screenshotHolder.reset()
        crashDataStore.reset()
    }
}
