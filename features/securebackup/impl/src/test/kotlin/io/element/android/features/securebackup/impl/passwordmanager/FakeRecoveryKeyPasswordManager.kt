/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.securebackup.impl.passwordmanager

import androidx.compose.runtime.Composable
import io.element.android.tests.testutils.lambda.lambdaError
import kotlinx.coroutines.flow.MutableStateFlow

class FakeRecoveryKeyPasswordManager(
    isEnabled: Boolean = true,
    private val hasSavedRecoveryKeyResult: () -> Boolean = { lambdaError() },
    private val fetchRecoveryKeyResult: () -> Result<String> = { lambdaError() },
    private val saveRecoveryKeyResult: (String) -> Result<Unit> = { lambdaError() },
) : RecoveryKeyPasswordManager, RecoveryKeyPasswordManager.Client {
    override val isEnabled = MutableStateFlow(isEnabled)

    override suspend fun hasSavedRecoveryKey(): Boolean = hasSavedRecoveryKeyResult()

    @Composable
    override fun rememberClient(): RecoveryKeyPasswordManager.Client = this

    override suspend fun fetchRecoveryKey(): Result<String> = fetchRecoveryKeyResult()

    override suspend fun saveRecoveryKey(recoveryKey: String): Result<Unit> = saveRecoveryKeyResult(recoveryKey)
}
