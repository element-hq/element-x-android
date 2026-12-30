/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.securebackup.impl.passwordmanager

/** Why the recovery key couldn't be filled from the password manager. */
enum class PasswordManagerError {
    /** The password manager has no recovery key for this account. */
    NotFound,

    /** The chosen credential isn't the recovery key of this account. */
    CredentialForAnotherAccount,
    Unknown,
}

/** Maps a failure of [RecoveryKeyPasswordManager.Client.fetchRecoveryKey] to the error to show, or `null` if the user cancelled. */
fun Throwable.toPasswordManagerError(): PasswordManagerError? = when (this) {
    is RecoveryKeyPasswordManagerException.Cancelled -> null
    is RecoveryKeyPasswordManagerException.NotFound -> PasswordManagerError.NotFound
    is RecoveryKeyPasswordManagerException.CredentialForAnotherAccount -> PasswordManagerError.CredentialForAnotherAccount
    else -> PasswordManagerError.Unknown
}
