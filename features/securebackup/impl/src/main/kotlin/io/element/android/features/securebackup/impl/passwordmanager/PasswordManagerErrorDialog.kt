/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.securebackup.impl.passwordmanager

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.element.android.features.securebackup.impl.R
import io.element.android.libraries.designsystem.components.dialogs.ErrorDialog
import io.element.android.libraries.ui.strings.CommonStrings

@Composable
fun PasswordManagerErrorDialog(
    error: PasswordManagerError,
    onDismiss: () -> Unit,
) {
    ErrorDialog(
        title = when (error) {
            PasswordManagerError.NotFound -> null
            PasswordManagerError.CredentialForAnotherAccount -> stringResource(id = R.string.screen_recovery_key_confirm_error_title)
            PasswordManagerError.Unknown -> stringResource(id = CommonStrings.common_something_went_wrong)
        },
        content = when (error) {
            PasswordManagerError.NotFound -> stringResource(id = R.string.screen_recovery_key_password_manager_error_not_found_android)
            PasswordManagerError.CredentialForAnotherAccount -> stringResource(id = R.string.screen_recovery_key_password_manager_error_wrong_account)
            PasswordManagerError.Unknown -> stringResource(id = CommonStrings.common_something_went_wrong_message)
        },
        onSubmit = onDismiss,
    )
}
