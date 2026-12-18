/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2022-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.rageshake.impl.bugreport

import android.os.Parcelable
import androidx.compose.foundation.text.input.TextFieldState
import io.element.android.libraries.architecture.AsyncAction
import kotlinx.parcelize.Parcelize

data class BugReportState(
    val description: TextFieldState,
    val ghIssueNumber: TextFieldState,
    val formState: BugReportFormState,
    val hasCrashLogs: Boolean,
    val canIncludeLogs: Boolean,
    val screenshotUri: String?,
    val sendingProgress: Float,
    val sending: AsyncAction<Unit>,
    val eventSink: (BugReportEvent) -> Unit
) {
    val submitEnabled = sending !is AsyncAction.Loading
    val isDescriptionInError = sending is AsyncAction.Failure &&
        sending.error is BugReportFormError.DescriptionTooShort
}

@Parcelize
data class BugReportFormState(
    val sendLogs: Boolean,
    val canContact: Boolean,
    val sendScreenshot: Boolean,
    val sendPushRules: Boolean,
) : Parcelable {
    companion object {
        val Default = BugReportFormState(
            sendLogs = true,
            canContact = false,
            sendScreenshot = false,
            sendPushRules = false,
        )
    }
}

private val GH_ISSUE_NUMBER_RANGE = 1..99_999

/**
 * Parse the GitHub issue number, return null if the text is not a valid issue number.
 */
internal fun CharSequence.toGhIssueNumber(): Int? {
    return toString().toIntOrNull()?.takeIf { it in GH_ISSUE_NUMBER_RANGE }
}
