/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.securebackup.impl.enter

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import app.cash.molecule.RecompositionMode
import app.cash.molecule.moleculeFlow
import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import io.element.android.features.securebackup.impl.passwordmanager.FakeRecoveryKeyPasswordManager
import io.element.android.features.securebackup.impl.passwordmanager.PasswordManagerError
import io.element.android.features.securebackup.impl.passwordmanager.RecoveryKeyPasswordManager
import io.element.android.features.securebackup.impl.passwordmanager.RecoveryKeyPasswordManagerException
import io.element.android.features.securebackup.impl.setup.views.RecoveryKeyUserStory
import io.element.android.features.securebackup.impl.setup.views.RecoveryKeyViewState
import io.element.android.features.securebackup.impl.tools.RecoveryKeyTools
import io.element.android.libraries.architecture.AsyncAction
import io.element.android.libraries.matrix.api.encryption.EncryptionService
import io.element.android.libraries.matrix.test.AN_EXCEPTION
import io.element.android.libraries.matrix.test.encryption.FakeEncryptionService
import io.element.android.tests.testutils.WarmUpRule
import io.element.android.tests.testutils.awaitLastSequentialItem
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test

class SecureBackupEnterRecoveryKeyPresenterTest {
    @get:Rule
    val warmUpRule = WarmUpRule()

    @Test
    fun `present - initial state`() = runTest {
        val presenter = createPresenter()
        moleculeFlow(RecompositionMode.Immediate) {
            presenter.present()
        }.test {
            val initialState = awaitItem()
            assertThat(initialState.isSubmitEnabled).isFalse()
            assertThat(initialState.recoveryKey.text.toString()).isEmpty()
            assertThat(initialState.submitAction).isEqualTo(AsyncAction.Uninitialized)
            assertThat(initialState.canFillFromPasswordManager).isTrue()
            assertThat(initialState.passwordManagerError).isNull()
            assertThat(initialState.recoveryKeyViewState).isEqualTo(
                RecoveryKeyViewState(
                    recoveryKeyUserStory = RecoveryKeyUserStory.Enter,
                    formattedRecoveryKey = "",
                    displayTextFieldContents = false,
                    inProgress = false,
                )
            )
        }
    }

    @Test
    fun `present - enter recovery key`() = runTest {
        val encryptionService = FakeEncryptionService()
        val presenter = createPresenter(encryptionService)
        moleculeFlow(RecompositionMode.Immediate) {
            presenter.present()
        }.test {
            val initialState = awaitItem()
            initialState.recoveryKey.setTextAndPlaceCursorAtEnd("1234")
            val withRecoveryKeyState = awaitItem()
            assertThat(withRecoveryKeyState.isSubmitEnabled).isTrue()
            assertThat(withRecoveryKeyState.recoveryKeyViewState).isEqualTo(
                RecoveryKeyViewState(
                    recoveryKeyUserStory = RecoveryKeyUserStory.Enter,
                    formattedRecoveryKey = "1234",
                    displayTextFieldContents = false,
                    inProgress = false,
                )
            )
            encryptionService.givenRecoverFailure(AN_EXCEPTION)
            withRecoveryKeyState.eventSink(SecureBackupEnterRecoveryKeyEvent.Submit)
            val loadingState = awaitItem()
            assertThat(loadingState.submitAction).isEqualTo(AsyncAction.Loading)
            assertThat(loadingState.isSubmitEnabled).isFalse()
            val errorState = awaitItem()
            assertThat(errorState.submitAction).isEqualTo(AsyncAction.Failure(AN_EXCEPTION))
            assertThat(errorState.isSubmitEnabled).isFalse()
            errorState.eventSink(SecureBackupEnterRecoveryKeyEvent.ClearDialog)
            val clearedState = awaitItem()
            assertThat(clearedState.submitAction).isEqualTo(AsyncAction.Uninitialized)
            assertThat(clearedState.isSubmitEnabled).isTrue()
            encryptionService.givenRecoverFailure(null)
            clearedState.eventSink(SecureBackupEnterRecoveryKeyEvent.Submit)
            val loadingState2 = awaitItem()
            assertThat(loadingState2.submitAction).isEqualTo(AsyncAction.Loading)
            assertThat(loadingState2.isSubmitEnabled).isFalse()
            val finalState = awaitItem()
            assertThat(finalState.submitAction).isEqualTo(AsyncAction.Success(Unit))
            assertThat(finalState.isSubmitEnabled).isFalse()
        }
    }

    @Test
    fun `present - password manager disabled`() = runTest {
        val presenter = createPresenter(passwordManager = FakeRecoveryKeyPasswordManager(isEnabled = false))
        moleculeFlow(RecompositionMode.Immediate) {
            presenter.present()
        }.test {
            assertThat(awaitItem().canFillFromPasswordManager).isFalse()
        }
    }

    @Test
    fun `present - fill from password manager checks the key straight away`() = runTest {
        val presenter = createPresenter(
            passwordManager = FakeRecoveryKeyPasswordManager(fetchRecoveryKeyResult = { Result.success(A_FORMATTED_RECOVERY_KEY) }),
        )
        moleculeFlow(RecompositionMode.Immediate) {
            presenter.present()
        }.test {
            awaitItem().eventSink(SecureBackupEnterRecoveryKeyEvent.FillFromPasswordManager)
            val filledState = awaitItem()
            assertThat(filledState.recoveryKeyViewState.formattedRecoveryKey).isEqualTo(A_FORMATTED_RECOVERY_KEY.replace(" ", ""))
            assertThat(filledState.submitAction).isEqualTo(AsyncAction.Loading)
            assertThat(awaitItem().submitAction).isEqualTo(AsyncAction.Success(Unit))
        }
    }

    @Test
    fun `present - fill from password manager with a wrong key shows the key error`() = runTest {
        val encryptionService = FakeEncryptionService().apply { givenRecoverFailure(AN_EXCEPTION) }
        val presenter = createPresenter(
            encryptionService = encryptionService,
            passwordManager = FakeRecoveryKeyPasswordManager(fetchRecoveryKeyResult = { Result.success("1234") }),
        )
        moleculeFlow(RecompositionMode.Immediate) {
            presenter.present()
        }.test {
            awaitItem().eventSink(SecureBackupEnterRecoveryKeyEvent.FillFromPasswordManager)
            val filledState = awaitItem()
            assertThat(filledState.recoveryKeyViewState.formattedRecoveryKey).isEqualTo("1234")
            assertThat(filledState.submitAction).isEqualTo(AsyncAction.Loading)
            assertThat(awaitItem().submitAction).isEqualTo(AsyncAction.Failure(AN_EXCEPTION))
        }
    }

    @Test
    fun `present - fill from password manager with another account's credential shows an error`() = runTest {
        val presenter = createPresenter(
            passwordManager = FakeRecoveryKeyPasswordManager(
                fetchRecoveryKeyResult = { Result.failure(RecoveryKeyPasswordManagerException.CredentialForAnotherAccount()) },
            ),
        )
        moleculeFlow(RecompositionMode.Immediate) {
            presenter.present()
        }.test {
            awaitItem().eventSink(SecureBackupEnterRecoveryKeyEvent.FillFromPasswordManager)
            val errorState = awaitItem()
            assertThat(errorState.passwordManagerError).isEqualTo(PasswordManagerError.CredentialForAnotherAccount)
            assertThat(errorState.recoveryKeyViewState.formattedRecoveryKey).isEmpty()
            assertThat(errorState.submitAction).isEqualTo(AsyncAction.Uninitialized)
            errorState.eventSink(SecureBackupEnterRecoveryKeyEvent.ClearDialog)
            assertThat(awaitItem().passwordManagerError).isNull()
        }
    }

    @Test
    fun `present - fill from password manager without a saved key shows an error`() = runTest {
        val presenter = createPresenter(
            passwordManager = FakeRecoveryKeyPasswordManager(fetchRecoveryKeyResult = { Result.failure(RecoveryKeyPasswordManagerException.NotFound()) }),
        )
        moleculeFlow(RecompositionMode.Immediate) {
            presenter.present()
        }.test {
            awaitItem().eventSink(SecureBackupEnterRecoveryKeyEvent.FillFromPasswordManager)
            assertThat(awaitItem().passwordManagerError).isEqualTo(PasswordManagerError.NotFound)
        }
    }

    @Test
    fun `present - fill from password manager failure shows an error`() = runTest {
        val presenter = createPresenter(
            passwordManager = FakeRecoveryKeyPasswordManager(fetchRecoveryKeyResult = { Result.failure(RecoveryKeyPasswordManagerException.Failed()) }),
        )
        moleculeFlow(RecompositionMode.Immediate) {
            presenter.present()
        }.test {
            awaitItem().eventSink(SecureBackupEnterRecoveryKeyEvent.FillFromPasswordManager)
            assertThat(awaitItem().passwordManagerError).isEqualTo(PasswordManagerError.Unknown)
        }
    }

    @Test
    fun `present - cancelling the password manager changes nothing`() = runTest {
        val presenter = createPresenter(
            passwordManager = FakeRecoveryKeyPasswordManager(fetchRecoveryKeyResult = { Result.failure(RecoveryKeyPasswordManagerException.Cancelled()) }),
        )
        moleculeFlow(RecompositionMode.Immediate) {
            presenter.present()
        }.test {
            awaitItem().eventSink(SecureBackupEnterRecoveryKeyEvent.FillFromPasswordManager)
            expectNoEvents()
        }
    }

    @Test
    fun `present - a pasted recovery key loses its spaces, but typing a key keeps them`() = runTest {
        val presenter = createPresenter()
        moleculeFlow(RecompositionMode.Immediate) {
            presenter.present()
        }.test {
            val initialState = awaitItem()
            initialState.enterRecoveryKey(A_FORMATTED_RECOVERY_KEY)
            val pastedState = awaitLastSequentialItem()
            assertThat(pastedState.recoveryKey.text.toString()).isEqualTo(A_FORMATTED_RECOVERY_KEY.replace(" ", ""))
            assertThat(pastedState.recoveryKeyViewState.formattedRecoveryKey).isEqualTo(A_FORMATTED_RECOVERY_KEY.replace(" ", ""))
            pastedState.enterRecoveryKey("1234 5678")
            assertThat(awaitLastSequentialItem().recoveryKey.text.toString()).isEqualTo("1234 5678")
        }
    }

    private companion object {
        const val A_FORMATTED_RECOVERY_KEY = "EsTM njec uHYA yHmh dQdW Nj4o bNRU 9jMN XGMc KUNM UFr5 R8GY"
    }

    /**
     * Replaces the text of the recovery key field the way the text field does it, i.e. applying the input transformation.
     */
    private fun SecureBackupEnterRecoveryKeyState.enterRecoveryKey(text: String) {
        recoveryKey.edit {
            replace(0, length, text)
            with(recoveryKeyInputTransformation) { transformInput() }
        }
    }

    private fun createPresenter(
        encryptionService: EncryptionService = FakeEncryptionService(),
        passwordManager: RecoveryKeyPasswordManager = FakeRecoveryKeyPasswordManager(),
    ) = SecureBackupEnterRecoveryKeyPresenter(
        encryptionService = encryptionService,
        recoveryKeyTools = RecoveryKeyTools(),
        passwordManager = passwordManager,
    )
}
