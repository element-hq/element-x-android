/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.securebackup.impl.passwordmanager

import androidx.compose.runtime.Composable
import kotlinx.coroutines.flow.StateFlow

/**
 * Stores the recovery key of the current account in the user's password manager.
 *
 * The account's full Matrix ID is the user name, keeping the key of each account apart.
 */
interface RecoveryKeyPasswordManager {
    /** Whether the user can keep their recovery key in a password manager. */
    val isEnabled: StateFlow<Boolean>

    /** Whether the key was saved or filled before, so a new key should replace it. */
    suspend fun hasSavedRecoveryKey(): Boolean

    /** Returns a client bound to the current activity, which shows the password manager's UI. */
    @Composable
    fun rememberClient(): Client

    interface Client {
        /**
         * Asks the user to choose the recovery key of this account from their password manager.
         * Fails with a [RecoveryKeyPasswordManagerException].
         */
        suspend fun fetchRecoveryKey(): Result<String>

        /**
         * Asks the user's password manager to save or replace the recovery key of this account.
         * Fails with a [RecoveryKeyPasswordManagerException].
         */
        suspend fun saveRecoveryKey(recoveryKey: String): Result<Unit>
    }
}

sealed class RecoveryKeyPasswordManagerException : Exception() {
    /** The user dismissed the password manager. */
    class Cancelled : RecoveryKeyPasswordManagerException()

    /** The password manager has no recovery key for this account. */
    class NotFound : RecoveryKeyPasswordManagerException()

    /** The chosen credential isn't the recovery key of this account. */
    class CredentialForAnotherAccount : RecoveryKeyPasswordManagerException()

    class Failed : RecoveryKeyPasswordManagerException()
}
