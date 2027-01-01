/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.securebackup.impl.enter

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import io.element.android.features.securebackup.impl.passwordmanager.PasswordManagerError
import io.element.android.features.securebackup.impl.setup.views.A_FORMATTED_RECOVERY_KEY
import io.element.android.features.securebackup.impl.setup.views.RecoveryKeyUserStory
import io.element.android.features.securebackup.impl.setup.views.RecoveryKeyViewState
import io.element.android.features.securebackup.impl.tools.RecoveryKeyInputTransformation
import io.element.android.features.securebackup.impl.tools.RecoveryKeyTools
import io.element.android.libraries.architecture.AsyncAction

open class SecureBackupEnterRecoveryKeyStatePreviewParam : PreviewParameterProvider<SecureBackupEnterRecoveryKeyState> {
    override val values: Sequence<SecureBackupEnterRecoveryKeyState>
        get() = sequenceOf(
            aSecureBackupEnterRecoveryKeyState(recoveryKey = ""),
            aSecureBackupEnterRecoveryKeyState(),
            aSecureBackupEnterRecoveryKeyState(submitAction = AsyncAction.Loading),
            aSecureBackupEnterRecoveryKeyState(submitAction = AsyncAction.Failure(Exception("A Failure"))),
            aSecureBackupEnterRecoveryKeyState(displayTextFieldContents = false),
            aSecureBackupEnterRecoveryKeyState(recoveryKey = "", canFillFromPasswordManager = true),
            aSecureBackupEnterRecoveryKeyState(canFillFromPasswordManager = true, passwordManagerError = PasswordManagerError.CredentialForAnotherAccount),
            aSecureBackupEnterRecoveryKeyState(canFillFromPasswordManager = true, passwordManagerError = PasswordManagerError.Unknown),
            aSecureBackupEnterRecoveryKeyState(recoveryKey = "", canFillFromPasswordManager = true, passwordManagerError = PasswordManagerError.NotFound),
        )
}

fun aSecureBackupEnterRecoveryKeyState(
    recoveryKey: String = A_FORMATTED_RECOVERY_KEY,
    isSubmitEnabled: Boolean = recoveryKey.isNotEmpty(),
    displayTextFieldContents: Boolean = true,
    submitAction: AsyncAction<Unit> = AsyncAction.Uninitialized,
    canFillFromPasswordManager: Boolean = false,
    passwordManagerError: PasswordManagerError? = null,
    eventSink: (SecureBackupEnterRecoveryKeyEvent) -> Unit = {},
) = SecureBackupEnterRecoveryKeyState(
    recoveryKey = TextFieldState(recoveryKey),
    recoveryKeyInputTransformation = RecoveryKeyInputTransformation(RecoveryKeyTools()),
    recoveryKeyViewState = RecoveryKeyViewState(
        recoveryKeyUserStory = RecoveryKeyUserStory.Enter,
        formattedRecoveryKey = recoveryKey,
        displayTextFieldContents = displayTextFieldContents,
        inProgress = submitAction.isLoading(),
    ),
    isSubmitEnabled = isSubmitEnabled,
    submitAction = submitAction,
    canFillFromPasswordManager = canFillFromPasswordManager,
    passwordManagerError = passwordManagerError,
    eventSink = eventSink,
)
