/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.securebackup.impl.passwordmanager

import android.app.Activity
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.credentials.CreatePasswordRequest
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetPasswordOption
import androidx.credentials.PasswordCredential
import androidx.credentials.exceptions.CreateCredentialCancellationException
import androidx.credentials.exceptions.CreateCredentialException
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.SingleIn
import io.element.android.appconfig.SecureBackupConfig
import io.element.android.features.enterprise.api.EnterpriseService
import io.element.android.features.securebackup.impl.loggerTagPasswordManager
import io.element.android.libraries.di.SessionScope
import io.element.android.libraries.di.annotations.SessionCoroutineScope
import io.element.android.libraries.featureflag.api.FeatureFlagService
import io.element.android.libraries.featureflag.api.FeatureFlags
import io.element.android.libraries.matrix.api.core.SessionId
import io.element.android.libraries.preferences.api.store.SessionPreferencesStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import timber.log.Timber

@SingleIn(SessionScope::class)
@ContributesBinding(SessionScope::class)
class DefaultRecoveryKeyPasswordManager(
    private val sessionId: SessionId,
    private val sessionPreferencesStore: SessionPreferencesStore,
    enterpriseService: EnterpriseService,
    featureFlagService: FeatureFlagService,
    @SessionCoroutineScope sessionCoroutineScope: CoroutineScope,
) : RecoveryKeyPasswordManager {
    override val isEnabled: StateFlow<Boolean> = featureFlagService.isFeatureEnabledFlow(FeatureFlags.RecoveryKeyPasswordManager)
        .map { isFeatureEnabled ->
            isFeatureEnabled && SecureBackupConfig.IS_RECOVERY_KEY_PASSWORD_MANAGER_ENABLED && enterpriseService.isRecoveryKeyPasswordManagerAllowed()
        }
        .stateIn(sessionCoroutineScope, SharingStarted.Eagerly, false)

    override suspend fun hasSavedRecoveryKey(): Boolean {
        return sessionPreferencesStore.isRecoveryKeySavedToPasswordManager().first()
    }

    @Composable
    override fun rememberClient(): RecoveryKeyPasswordManager.Client {
        val activity = LocalActivity.current
        return remember(activity) { CredentialManagerClient(activity) }
    }

    private inner class CredentialManagerClient(
        // Credential Manager shows its UI over an activity, the application context isn't enough.
        private val activity: Activity?,
    ) : RecoveryKeyPasswordManager.Client {
        private val userId = sessionId.value

        override suspend fun fetchRecoveryKey(): Result<String> {
            val activity = activity ?: return failure("No activity to fetch the recovery key from.")
            val request = GetCredentialRequest(listOf(GetPasswordOption(allowedUserIds = setOf(userId))))
            val credential = try {
                CredentialManager.create(activity).getCredential(activity, request).credential
            } catch (_: GetCredentialCancellationException) {
                return Result.failure(RecoveryKeyPasswordManagerException.Cancelled())
            } catch (_: NoCredentialException) {
                Timber.tag(loggerTagPasswordManager.value).i("The password manager has no recovery key for $userId.")
                return Result.failure(RecoveryKeyPasswordManagerException.NotFound())
            } catch (e: GetCredentialException) {
                return failure("Failed fetching the recovery key: ${e.type}")
            }
            if (credential !is PasswordCredential) {
                return failure("The password manager returned an unexpected credential.")
            }
            if (credential.id != userId) {
                Timber.tag(loggerTagPasswordManager.value).e("The chosen credential isn't the recovery key of $userId.")
                return Result.failure(RecoveryKeyPasswordManagerException.CredentialForAnotherAccount())
            }
            sessionPreferencesStore.setRecoveryKeySavedToPasswordManager(true)
            return Result.success(credential.password)
        }

        override suspend fun saveRecoveryKey(recoveryKey: String): Result<Unit> {
            val activity = activity ?: return failure("No activity to save the recovery key from.")
            try {
                CredentialManager.create(activity).createCredential(activity, CreatePasswordRequest(id = userId, password = recoveryKey))
            } catch (_: CreateCredentialCancellationException) {
                return Result.failure(RecoveryKeyPasswordManagerException.Cancelled())
            } catch (e: CreateCredentialException) {
                return failure("Failed saving the recovery key: ${e.type}")
            }
            sessionPreferencesStore.setRecoveryKeySavedToPasswordManager(true)
            return Result.success(Unit)
        }

        // Only log fixed text and error types, an error message might quote the key.
        private fun <T> failure(message: String): Result<T> {
            Timber.tag(loggerTagPasswordManager.value).e(message)
            return Result.failure(RecoveryKeyPasswordManagerException.Failed())
        }
    }
}
