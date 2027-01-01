/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.securebackup.impl.generate

import app.cash.molecule.RecompositionMode
import app.cash.molecule.moleculeFlow
import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import io.element.android.features.securebackup.impl.passwordmanager.FakeRecoveryKeyPasswordManager
import io.element.android.features.securebackup.impl.passwordmanager.RecoveryKeyPasswordManager
import io.element.android.features.securebackup.impl.passwordmanager.RecoveryKeyPasswordManagerException
import io.element.android.libraries.androidutils.clipboard.FakeClipboardHelper
import io.element.android.libraries.androidutils.toast.FakeToastHelper
import io.element.android.libraries.architecture.AsyncAction
import io.element.android.libraries.matrix.api.encryption.EncryptionService
import io.element.android.libraries.matrix.test.AN_EXCEPTION
import io.element.android.libraries.matrix.test.A_RECOVERY_KEY
import io.element.android.libraries.matrix.test.encryption.FakeEncryptionService
import io.element.android.tests.testutils.WarmUpRule
import io.element.android.tests.testutils.lambda.lambdaRecorder
import io.element.android.tests.testutils.lambda.value
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test

class SecureBackupGenerateKeyPresenterTest {
    @get:Rule
    val warmUpRule = WarmUpRule()

    @Test
    fun `present - the key is generated up front but not activated`() = runTest {
        val activateRecoveryKeyLambda = lambdaRecorder<Result<Unit>> { Result.success(Unit) }
        val presenter = createPresenter(
            encryptionService = FakeEncryptionService(
                generateRecoveryKeyLambda = { A_RECOVERY_KEY },
                activateRecoveryKeyLambda = activateRecoveryKeyLambda,
            ),
        )
        moleculeFlow(RecompositionMode.Immediate) {
            presenter.present()
        }.test {
            val initialState = awaitItem()
            assertThat(initialState.recoveryKey).isEqualTo(A_RECOVERY_KEY)
            assertThat(initialState.isReplacingExistingKey).isTrue()
            assertThat(initialState.showSaveConfirmationDialog).isFalse()
            assertThat(initialState.activateAction).isEqualTo(AsyncAction.Uninitialized)
            assertThat(initialState.isCompleted).isFalse()
            activateRecoveryKeyLambda.assertions().isNeverCalled()
        }
    }

    @Test
    fun `present - the first key is not replacing an existing one`() = runTest {
        val presenter = createPresenter(isReplacingExistingKey = false)
        moleculeFlow(RecompositionMode.Immediate) {
            presenter.present()
        }.test {
            assertThat(awaitItem().isReplacingExistingKey).isFalse()
        }
    }

    @Test
    fun `present - continuing asks to confirm that the key is saved, and it can be dismissed`() = runTest {
        val activateRecoveryKeyLambda = lambdaRecorder<Result<Unit>> { Result.success(Unit) }
        val presenter = createPresenter(
            encryptionService = FakeEncryptionService(activateRecoveryKeyLambda = activateRecoveryKeyLambda),
        )
        moleculeFlow(RecompositionMode.Immediate) {
            presenter.present()
        }.test {
            val initialState = awaitItem()
            initialState.eventSink(SecureBackupGenerateKeyEvent.Continue)
            val confirmingState = awaitItem()
            assertThat(confirmingState.showSaveConfirmationDialog).isTrue()
            confirmingState.eventSink(SecureBackupGenerateKeyEvent.DismissConfirmation)
            assertThat(awaitItem().showSaveConfirmationDialog).isFalse()
            activateRecoveryKeyLambda.assertions().isNeverCalled()
        }
    }

    @Test
    fun `present - confirming that the key is saved activates it`() = runTest {
        val activateRecoveryKeyLambda = lambdaRecorder<Result<Unit>> { Result.success(Unit) }
        val presenter = createPresenter(
            encryptionService = FakeEncryptionService(activateRecoveryKeyLambda = activateRecoveryKeyLambda),
        )
        moleculeFlow(RecompositionMode.Immediate) {
            presenter.present()
        }.test {
            val initialState = awaitItem()
            initialState.eventSink(SecureBackupGenerateKeyEvent.Continue)
            val confirmingState = awaitItem()
            confirmingState.eventSink(SecureBackupGenerateKeyEvent.ConfirmSaved)
            assertThat(awaitItem().showSaveConfirmationDialog).isFalse()
            assertThat(awaitItem().activateAction).isEqualTo(AsyncAction.Loading)
            val completedState = awaitItem()
            assertThat(completedState.activateAction).isEqualTo(AsyncAction.Success(Unit))
            assertThat(completedState.isCompleted).isTrue()
            activateRecoveryKeyLambda.assertions().isCalledOnce()
        }
    }

    @Test
    fun `present - a failure to activate the key can be dismissed and retried`() = runTest {
        var result: Result<Unit> = Result.failure(AN_EXCEPTION)
        val presenter = createPresenter(
            encryptionService = FakeEncryptionService(activateRecoveryKeyLambda = { result }),
        )
        moleculeFlow(RecompositionMode.Immediate) {
            presenter.present()
        }.test {
            val initialState = awaitItem()
            initialState.eventSink(SecureBackupGenerateKeyEvent.ConfirmSaved)
            assertThat(awaitItem().activateAction).isEqualTo(AsyncAction.Loading)
            val failureState = awaitItem()
            assertThat(failureState.activateAction).isEqualTo(AsyncAction.Failure(AN_EXCEPTION))
            assertThat(failureState.isCompleted).isFalse()
            failureState.eventSink(SecureBackupGenerateKeyEvent.DismissError)
            val dismissedState = awaitItem()
            assertThat(dismissedState.activateAction).isEqualTo(AsyncAction.Uninitialized)
            // The same key is still shown, and can be activated this time.
            assertThat(dismissedState.recoveryKey).isEqualTo(initialState.recoveryKey)
            result = Result.success(Unit)
            dismissedState.eventSink(SecureBackupGenerateKeyEvent.ConfirmSaved)
            assertThat(awaitItem().activateAction).isEqualTo(AsyncAction.Loading)
            assertThat(awaitItem().isCompleted).isTrue()
        }
    }

    @Test
    fun `present - copying the key puts it on the clipboard as a sensitive text`() = runTest {
        val clipboardHelper = FakeClipboardHelper()
        val presenter = createPresenter(
            encryptionService = FakeEncryptionService(generateRecoveryKeyLambda = { A_RECOVERY_KEY }),
            clipboardHelper = clipboardHelper,
        )
        moleculeFlow(RecompositionMode.Immediate) {
            presenter.present()
        }.test {
            awaitItem().eventSink(SecureBackupGenerateKeyEvent.CopyRecoveryKey)
            assertThat(clipboardHelper.clipboardContents).isEqualTo(A_RECOVERY_KEY)
            assertThat(clipboardHelper.isSensitive).isTrue()
        }
    }

    @Test
    fun `present - password manager disabled`() = runTest {
        val presenter = createPresenter(passwordManager = FakeRecoveryKeyPasswordManager(isEnabled = false))
        moleculeFlow(RecompositionMode.Immediate) {
            presenter.present()
        }.test {
            assertThat(awaitItem().canSaveToPasswordManager).isFalse()
        }
    }

    @Test
    fun `present - a key saved on this screen isn't saved again once active`() = runTest {
        val saveRecoveryKeyResult = lambdaRecorder<String, Result<Unit>> { Result.success(Unit) }
        val presenter = createPresenter(
            encryptionService = FakeEncryptionService(generateRecoveryKeyLambda = { A_RECOVERY_KEY }, activateRecoveryKeyLambda = { Result.success(Unit) }),
            passwordManager = FakeRecoveryKeyPasswordManager(hasSavedRecoveryKeyResult = { true }, saveRecoveryKeyResult = saveRecoveryKeyResult),
        )
        moleculeFlow(RecompositionMode.Immediate) {
            presenter.present()
        }.test {
            val initialState = awaitItem()
            assertThat(initialState.canSaveToPasswordManager).isTrue()
            initialState.eventSink(SecureBackupGenerateKeyEvent.SaveToPasswordManager)
            initialState.eventSink(SecureBackupGenerateKeyEvent.ConfirmSaved)
            assertThat(awaitItem().activateAction).isEqualTo(AsyncAction.Loading)
            assertThat(awaitItem().isCompleted).isTrue()
            saveRecoveryKeyResult.assertions().isCalledOnce().with(value(A_RECOVERY_KEY))
        }
    }

    @Test
    fun `present - activating replaces a key saved before`() = runTest {
        // Failures are ignored, the new key is already active.
        val saveRecoveryKeyResult = lambdaRecorder<String, Result<Unit>> { Result.failure(RecoveryKeyPasswordManagerException.Failed()) }
        val presenter = createPresenter(
            encryptionService = FakeEncryptionService(generateRecoveryKeyLambda = { A_RECOVERY_KEY }, activateRecoveryKeyLambda = { Result.success(Unit) }),
            passwordManager = FakeRecoveryKeyPasswordManager(hasSavedRecoveryKeyResult = { true }, saveRecoveryKeyResult = saveRecoveryKeyResult),
        )
        moleculeFlow(RecompositionMode.Immediate) {
            presenter.present()
        }.test {
            awaitItem().eventSink(SecureBackupGenerateKeyEvent.ConfirmSaved)
            assertThat(awaitItem().activateAction).isEqualTo(AsyncAction.Loading)
            val completedState = awaitItem()
            assertThat(completedState.isCompleted).isTrue()
            assertThat(completedState.showPasswordManagerError).isFalse()
            saveRecoveryKeyResult.assertions().isCalledOnce().with(value(A_RECOVERY_KEY))
        }
    }

    @Test
    fun `present - activating without a key saved before doesn't save`() = runTest {
        val presenter = createPresenter(
            encryptionService = FakeEncryptionService(activateRecoveryKeyLambda = { Result.success(Unit) }),
            passwordManager = FakeRecoveryKeyPasswordManager(hasSavedRecoveryKeyResult = { false }),
        )
        moleculeFlow(RecompositionMode.Immediate) {
            presenter.present()
        }.test {
            awaitItem().eventSink(SecureBackupGenerateKeyEvent.ConfirmSaved)
            assertThat(awaitItem().activateAction).isEqualTo(AsyncAction.Loading)
            assertThat(awaitItem().isCompleted).isTrue()
        }
    }

    @Test
    fun `present - failing to activate doesn't update the password manager`() = runTest {
        val presenter = createPresenter(
            encryptionService = FakeEncryptionService(activateRecoveryKeyLambda = { Result.failure(AN_EXCEPTION) }),
            passwordManager = FakeRecoveryKeyPasswordManager(),
        )
        moleculeFlow(RecompositionMode.Immediate) {
            presenter.present()
        }.test {
            awaitItem().eventSink(SecureBackupGenerateKeyEvent.ConfirmSaved)
            assertThat(awaitItem().activateAction).isEqualTo(AsyncAction.Loading)
            assertThat(awaitItem().activateAction).isEqualTo(AsyncAction.Failure(AN_EXCEPTION))
        }
    }

    @Test
    fun `present - saving to password manager failure shows an error`() = runTest {
        val presenter = createPresenter(
            passwordManager = FakeRecoveryKeyPasswordManager(saveRecoveryKeyResult = { Result.failure(RecoveryKeyPasswordManagerException.Failed()) }),
        )
        moleculeFlow(RecompositionMode.Immediate) {
            presenter.present()
        }.test {
            awaitItem().eventSink(SecureBackupGenerateKeyEvent.SaveToPasswordManager)
            val errorState = awaitItem()
            assertThat(errorState.showPasswordManagerError).isTrue()
            errorState.eventSink(SecureBackupGenerateKeyEvent.DismissPasswordManagerError)
            assertThat(awaitItem().showPasswordManagerError).isFalse()
        }
    }

    @Test
    fun `present - cancelling the save changes nothing`() = runTest {
        val presenter = createPresenter(
            passwordManager = FakeRecoveryKeyPasswordManager(saveRecoveryKeyResult = { Result.failure(RecoveryKeyPasswordManagerException.Cancelled()) }),
        )
        moleculeFlow(RecompositionMode.Immediate) {
            presenter.present()
        }.test {
            awaitItem().eventSink(SecureBackupGenerateKeyEvent.SaveToPasswordManager)
            expectNoEvents()
        }
    }

    private fun createPresenter(
        isReplacingExistingKey: Boolean = true,
        encryptionService: EncryptionService = FakeEncryptionService(),
        clipboardHelper: FakeClipboardHelper = FakeClipboardHelper(),
        passwordManager: RecoveryKeyPasswordManager = FakeRecoveryKeyPasswordManager(hasSavedRecoveryKeyResult = { false }),
    ) = SecureBackupGenerateKeyPresenter(
        isReplacingExistingKey = isReplacingExistingKey,
        encryptionService = encryptionService,
        clipboardHelper = clipboardHelper,
        toastHelper = FakeToastHelper(),
        passwordManager = passwordManager,
    )
}
