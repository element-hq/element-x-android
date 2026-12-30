/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.securebackup.impl.enter

import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldState
import io.element.android.features.securebackup.impl.passwordmanager.PasswordManagerError
import io.element.android.features.securebackup.impl.setup.views.RecoveryKeyViewState
import io.element.android.libraries.architecture.AsyncAction

data class SecureBackupEnterRecoveryKeyState(
    val recoveryKey: TextFieldState,
    /** Applied to [recoveryKey] by the text field. */
    val recoveryKeyInputTransformation: InputTransformation,
    val recoveryKeyViewState: RecoveryKeyViewState,
    val isSubmitEnabled: Boolean,
    val submitAction: AsyncAction<Unit>,
    val canFillFromPasswordManager: Boolean,
    val passwordManagerError: PasswordManagerError?,
    val eventSink: (SecureBackupEnterRecoveryKeyEvent) -> Unit
)
