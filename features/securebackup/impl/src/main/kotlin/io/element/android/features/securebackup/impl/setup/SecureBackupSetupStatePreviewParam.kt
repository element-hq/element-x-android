/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.securebackup.impl.setup

import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import io.element.android.features.securebackup.impl.setup.views.A_FORMATTED_RECOVERY_KEY
import io.element.android.features.securebackup.impl.setup.views.RecoveryKeyUserStory
import io.element.android.features.securebackup.impl.setup.views.RecoveryKeyViewState

open class SecureBackupSetupStatePreviewParam : PreviewParameterProvider<SecureBackupSetupState> {
    override val values: Sequence<SecureBackupSetupState>
        get() = sequenceOf(
            aSecureBackupSetupState(setupState = SetupState.Init),
            aSecureBackupSetupState(setupState = SetupState.Creating),
            aSecureBackupSetupState(setupState = SetupState.Created(A_FORMATTED_RECOVERY_KEY)),
            aSecureBackupSetupState(setupState = SetupState.CreatedAndSaved(A_FORMATTED_RECOVERY_KEY)),
            aSecureBackupSetupState(
                setupState = SetupState.CreatedAndSaved(A_FORMATTED_RECOVERY_KEY),
                showSaveConfirmationDialog = true,
            ),
            aSecureBackupSetupState(setupState = SetupState.Error(SetupErrorType.Unknown)),
            aSecureBackupSetupState(setupState = SetupState.Error(SetupErrorType.Network)),
            aSecureBackupSetupState(setupState = SetupState.Created(A_FORMATTED_RECOVERY_KEY), canSaveToPasswordManager = true),
            aSecureBackupSetupState(
                setupState = SetupState.Created(A_FORMATTED_RECOVERY_KEY),
                canSaveToPasswordManager = true,
                showPasswordManagerError = true,
            ),
            // Add other states here
        )
}

fun aSecureBackupSetupState(
    setupState: SetupState = SetupState.Init,
    showSaveConfirmationDialog: Boolean = false,
    canSaveToPasswordManager: Boolean = false,
    showPasswordManagerError: Boolean = false,
    isFinished: Boolean = false,
    eventSink: (SecureBackupSetupEvent) -> Unit = {},
) = SecureBackupSetupState(
    isChangeRecoveryKeyUserStory = false,
    setupState = setupState,
    showSaveConfirmationDialog = showSaveConfirmationDialog,
    canSaveToPasswordManager = canSaveToPasswordManager,
    showPasswordManagerError = showPasswordManagerError,
    isFinished = isFinished,
    recoveryKeyViewState = setupState.toRecoveryKeyViewState(),
    eventSink = eventSink
)

private fun SetupState.toRecoveryKeyViewState(): RecoveryKeyViewState {
    return RecoveryKeyViewState(
        recoveryKeyUserStory = RecoveryKeyUserStory.Setup,
        formattedRecoveryKey = recoveryKey(),
        displayTextFieldContents = true,
        inProgress = this is SetupState.Creating,
    )
}
