/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.securebackup.impl.setup

import app.cash.molecule.RecompositionMode
import app.cash.molecule.moleculeFlow
import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import io.element.android.features.securebackup.impl.R
import io.element.android.features.securebackup.impl.passwordmanager.FakeRecoveryKeyPasswordManager
import io.element.android.features.securebackup.impl.passwordmanager.RecoveryKeyPasswordManager
import io.element.android.features.securebackup.impl.passwordmanager.RecoveryKeyPasswordManagerException
import io.element.android.features.securebackup.impl.setup.views.RecoveryKeyUserStory
import io.element.android.features.securebackup.impl.setup.views.RecoveryKeyViewState
import io.element.android.libraries.androidutils.clipboard.ClipboardHelper
import io.element.android.libraries.androidutils.clipboard.FakeClipboardHelper
import io.element.android.libraries.androidutils.toast.FakeToastHelper
import io.element.android.libraries.androidutils.toast.ToastHelper
import io.element.android.libraries.matrix.api.encryption.EnableRecoveryProgress
import io.element.android.libraries.matrix.api.encryption.EncryptionService
import io.element.android.libraries.matrix.api.exception.ClientException
import io.element.android.libraries.matrix.test.A_RECOVERY_KEY
import io.element.android.libraries.matrix.test.encryption.FakeEncryptionService
import io.element.android.tests.testutils.WarmUpRule
import io.element.android.tests.testutils.lambda.lambdaRecorder
import io.element.android.tests.testutils.lambda.value
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test

class SecureBackupSetupPresenterTest {
    @get:Rule
    val warmUpRule = WarmUpRule()

    @Test
    fun `present - initial state`() = runTest {
        val presenter = createSecureBackupSetupPresenter()
        moleculeFlow(RecompositionMode.Immediate) {
            presenter.present()
        }.test {
            val initialState = awaitItem()
            assertThat(initialState.isChangeRecoveryKeyUserStory).isFalse()
            assertThat(initialState.setupState).isEqualTo(SetupState.Init)
            assertThat(initialState.showSaveConfirmationDialog).isFalse()
            assertThat(initialState.canSaveToPasswordManager).isTrue()
            assertThat(initialState.showPasswordManagerError).isFalse()
            assertThat(initialState.isFinished).isFalse()
            assertThat(initialState.recoveryKeyViewState).isEqualTo(
                RecoveryKeyViewState(
                    recoveryKeyUserStory = RecoveryKeyUserStory.Setup,
                    formattedRecoveryKey = null,
                    displayTextFieldContents = true,
                    inProgress = false,
                )
            )
        }
    }

    @Test
    fun `present - create recovery key and save it`() = runTest {
        val encryptionService = FakeEncryptionService()
        val presenter = createSecureBackupSetupPresenter(
            encryptionService = encryptionService
        )
        moleculeFlow(RecompositionMode.Immediate) {
            presenter.present()
        }.test {
            val initialState = awaitItem()
            initialState.eventSink.invoke(SecureBackupSetupEvent.CreateRecoveryKey)
            val creatingState = awaitItem()
            assertThat(creatingState.setupState).isEqualTo(SetupState.Creating)
            assertThat(creatingState.recoveryKeyViewState).isEqualTo(
                RecoveryKeyViewState(
                    recoveryKeyUserStory = RecoveryKeyUserStory.Setup,
                    formattedRecoveryKey = null,
                    displayTextFieldContents = true,
                    inProgress = true,
                )
            )
            encryptionService.emitEnableRecoveryProgress(EnableRecoveryProgress.Done(A_RECOVERY_KEY))
            val createdState = awaitItem()
            assertThat(createdState.setupState).isEqualTo(SetupState.Created(A_RECOVERY_KEY))
            assertThat(createdState.recoveryKeyViewState).isEqualTo(
                RecoveryKeyViewState(
                    recoveryKeyUserStory = RecoveryKeyUserStory.Setup,
                    formattedRecoveryKey = A_RECOVERY_KEY,
                    displayTextFieldContents = true,
                    inProgress = false,
                )
            )
            createdState.eventSink.invoke(SecureBackupSetupEvent.RecoveryKeyHasBeenSaved)
            val createdAndSaveState = awaitItem()
            assertThat(createdAndSaveState.setupState).isInstanceOf(SetupState.CreatedAndSaved::class.java)
            createdAndSaveState.eventSink.invoke(SecureBackupSetupEvent.Done)
            val doneState = awaitItem()
            assertThat(doneState.showSaveConfirmationDialog).isTrue()
            doneState.eventSink.invoke(SecureBackupSetupEvent.DismissDialog)
            val doneStateCancelled = awaitItem()
            assertThat(doneStateCancelled.showSaveConfirmationDialog).isFalse()
        }
    }

    @Test
    fun `present - initial state change key`() = runTest {
        val presenter = createSecureBackupSetupPresenter(
            isChangeRecoveryKeyUserStory = true,
        )
        moleculeFlow(RecompositionMode.Immediate) {
            presenter.present()
        }.test {
            val initialState = awaitItem()
            assertThat(initialState.isChangeRecoveryKeyUserStory).isTrue()
            assertThat(initialState.setupState).isEqualTo(SetupState.Init)
            assertThat(initialState.recoveryKeyViewState).isEqualTo(
                RecoveryKeyViewState(
                    recoveryKeyUserStory = RecoveryKeyUserStory.Change,
                    formattedRecoveryKey = null,
                    displayTextFieldContents = true,
                    inProgress = false,
                )
            )
        }
    }

    @Test
    fun `present - handle errors`() = runTest {
        val encryptionService = FakeEncryptionService(
            enableRecoveryLambda = { _, _ -> Result.failure(IllegalStateException("Test error")) }
        )
        val presenter = createSecureBackupSetupPresenter(
            isChangeRecoveryKeyUserStory = false,
            encryptionService = encryptionService
        )
        moleculeFlow(RecompositionMode.Immediate) {
            presenter.present()
        }.test {
            val initialState = awaitItem()
            assertThat(initialState.isChangeRecoveryKeyUserStory).isFalse()
            assertThat(initialState.setupState).isEqualTo(SetupState.Init)

            initialState.eventSink(SecureBackupSetupEvent.CreateRecoveryKey)
            val creatingState = awaitItem()
            assertThat(creatingState.setupState).isEqualTo(SetupState.Creating)
            val failedState = awaitItem()
            assertThat(failedState.setupState).isEqualTo(SetupState.Error(SetupErrorType.Unknown))
            failedState.eventSink(SecureBackupSetupEvent.DismissDialog)

            val finalState = awaitItem()
            assertThat(finalState.setupState).isEqualTo(SetupState.Init)
        }
    }

    @Test
    fun `present - network error when creating the recovery key`() = runTest {
        val encryptionService = FakeEncryptionService(
            enableRecoveryLambda = { _, _ ->
                Result.failure(
                    ClientException.Generic(
                        message = "error sending request for url (https://matrix.org/_matrix/client/v3/keys/backup/version)",
                        details = null,
                    )
                )
            }
        )
        val presenter = createSecureBackupSetupPresenter(
            isChangeRecoveryKeyUserStory = false,
            encryptionService = encryptionService
        )
        moleculeFlow(RecompositionMode.Immediate) {
            presenter.present()
        }.test {
            val initialState = awaitItem()
            initialState.eventSink(SecureBackupSetupEvent.CreateRecoveryKey)
            val creatingState = awaitItem()
            assertThat(creatingState.setupState).isEqualTo(SetupState.Creating)
            val failedState = awaitItem()
            assertThat(failedState.setupState).isEqualTo(SetupState.Error(SetupErrorType.Network))
            failedState.eventSink(SecureBackupSetupEvent.DismissDialog)

            val finalState = awaitItem()
            assertThat(finalState.setupState).isEqualTo(SetupState.Init)
        }
    }

    @Test
    fun `present - change recovery key and save it`() = runTest {
        val encryptionService = FakeEncryptionService()
        val presenter = createSecureBackupSetupPresenter(
            isChangeRecoveryKeyUserStory = true,
            encryptionService = encryptionService
        )
        moleculeFlow(RecompositionMode.Immediate) {
            presenter.present()
        }.test {
            val initialState = awaitItem()
            initialState.eventSink.invoke(SecureBackupSetupEvent.CreateRecoveryKey)
            val creatingState = awaitItem()
            assertThat(creatingState.setupState).isEqualTo(SetupState.Creating)
            assertThat(creatingState.recoveryKeyViewState).isEqualTo(
                RecoveryKeyViewState(
                    recoveryKeyUserStory = RecoveryKeyUserStory.Change,
                    formattedRecoveryKey = null,
                    displayTextFieldContents = true,
                    inProgress = true,
                )
            )
            val createdState = awaitItem()
            assertThat(createdState.setupState).isEqualTo(SetupState.Created(FakeEncryptionService.FAKE_RECOVERY_KEY))
            assertThat(createdState.recoveryKeyViewState).isEqualTo(
                RecoveryKeyViewState(
                    recoveryKeyUserStory = RecoveryKeyUserStory.Change,
                    formattedRecoveryKey = FakeEncryptionService.FAKE_RECOVERY_KEY,
                    displayTextFieldContents = true,
                    inProgress = false,
                )
            )
            createdState.eventSink.invoke(SecureBackupSetupEvent.RecoveryKeyHasBeenSaved)
            val createdAndSaveState = awaitItem()
            assertThat(createdAndSaveState.setupState).isInstanceOf(SetupState.CreatedAndSaved::class.java)
            createdAndSaveState.eventSink.invoke(SecureBackupSetupEvent.Done)
            val doneState = awaitItem()
            assertThat(doneState.showSaveConfirmationDialog).isTrue()
            doneState.eventSink.invoke(SecureBackupSetupEvent.DismissDialog)
            val doneStateCancelled = awaitItem()
            assertThat(doneStateCancelled.showSaveConfirmationDialog).isFalse()
        }
    }

    @Test
    fun `present - copy recovery key on old device shows a toast`() = runTest {
        val encryptionService = FakeEncryptionService()
        val clipboardHelper = FakeClipboardHelper(isOldDevice = true)
        val toastHelper = FakeToastHelper()
        val presenter = createSecureBackupSetupPresenter(
            encryptionService = encryptionService,
            clipboardHelper = clipboardHelper,
            toastHelper = toastHelper,
        )
        moleculeFlow(RecompositionMode.Immediate) {
            presenter.present()
        }.test {
            awaitItem().eventSink.invoke(SecureBackupSetupEvent.CreateRecoveryKey)
            skipItems(1)
            encryptionService.emitEnableRecoveryProgress(EnableRecoveryProgress.Done(A_RECOVERY_KEY))
            val createdState = awaitItem()
            createdState.eventSink.invoke(SecureBackupSetupEvent.CopyRecoveryKey)
            assertThat(clipboardHelper.clipboardContents).isEqualTo(A_RECOVERY_KEY)
            assertThat(clipboardHelper.isSensitive).isTrue()
            assertThat(toastHelper.shownToasts).containsExactly(R.string.screen_recovery_key_copied_to_clipboard)
            assertThat(awaitItem().setupState).isInstanceOf(SetupState.CreatedAndSaved::class.java)
        }
    }

    @Test
    fun `present - copy recovery key on new device does not show a toast`() = runTest {
        val encryptionService = FakeEncryptionService()
        val clipboardHelper = FakeClipboardHelper(isOldDevice = false)
        val toastHelper = FakeToastHelper()
        val presenter = createSecureBackupSetupPresenter(
            encryptionService = encryptionService,
            clipboardHelper = clipboardHelper,
            toastHelper = toastHelper,
        )
        moleculeFlow(RecompositionMode.Immediate) {
            presenter.present()
        }.test {
            awaitItem().eventSink.invoke(SecureBackupSetupEvent.CreateRecoveryKey)
            skipItems(1)
            encryptionService.emitEnableRecoveryProgress(EnableRecoveryProgress.Done(A_RECOVERY_KEY))
            val createdState = awaitItem()
            createdState.eventSink.invoke(SecureBackupSetupEvent.CopyRecoveryKey)
            assertThat(clipboardHelper.clipboardContents).isEqualTo(A_RECOVERY_KEY)
            assertThat(clipboardHelper.isSensitive).isTrue()
            assertThat(toastHelper.shownToasts).isEmpty()
            assertThat(awaitItem().setupState).isInstanceOf(SetupState.CreatedAndSaved::class.java)
        }
    }

    @Test
    fun `present - password manager disabled`() = runTest {
        val presenter = createSecureBackupSetupPresenter(passwordManager = FakeRecoveryKeyPasswordManager(isEnabled = false))
        moleculeFlow(RecompositionMode.Immediate) {
            presenter.present()
        }.test {
            assertThat(awaitItem().canSaveToPasswordManager).isFalse()
        }
    }

    @Test
    fun `present - save to password manager lets the user continue and skips the update`() = runTest {
        val encryptionService = FakeEncryptionService()
        val saveRecoveryKeyResult = lambdaRecorder<String, Result<Unit>> { Result.success(Unit) }
        val presenter = createSecureBackupSetupPresenter(
            encryptionService = encryptionService,
            passwordManager = FakeRecoveryKeyPasswordManager(saveRecoveryKeyResult = saveRecoveryKeyResult),
        )
        moleculeFlow(RecompositionMode.Immediate) {
            presenter.present()
        }.test {
            val createdState = createKey(encryptionService)
            createdState.eventSink(SecureBackupSetupEvent.SaveToPasswordManager)
            val savedState = awaitItem()
            assertThat(savedState.setupState).isEqualTo(SetupState.CreatedAndSaved(A_RECOVERY_KEY))
            savedState.eventSink(SecureBackupSetupEvent.Finish)
            assertThat(awaitItem().isFinished).isTrue()
            // Saved once from the button, not again when finishing.
            saveRecoveryKeyResult.assertions().isCalledOnce().with(value(A_RECOVERY_KEY))
        }
    }

    @Test
    fun `present - cancelling the save changes nothing`() = runTest {
        val encryptionService = FakeEncryptionService()
        val presenter = createSecureBackupSetupPresenter(
            encryptionService = encryptionService,
            passwordManager = FakeRecoveryKeyPasswordManager(
                saveRecoveryKeyResult = { Result.failure(RecoveryKeyPasswordManagerException.Cancelled()) },
            ),
        )
        moleculeFlow(RecompositionMode.Immediate) {
            presenter.present()
        }.test {
            createKey(encryptionService).eventSink(SecureBackupSetupEvent.SaveToPasswordManager)
            expectNoEvents()
        }
    }

    @Test
    fun `present - save to password manager failure shows an error`() = runTest {
        val encryptionService = FakeEncryptionService()
        val presenter = createSecureBackupSetupPresenter(
            encryptionService = encryptionService,
            passwordManager = FakeRecoveryKeyPasswordManager(
                saveRecoveryKeyResult = { Result.failure(RecoveryKeyPasswordManagerException.Failed()) },
            ),
        )
        moleculeFlow(RecompositionMode.Immediate) {
            presenter.present()
        }.test {
            createKey(encryptionService).eventSink(SecureBackupSetupEvent.SaveToPasswordManager)
            val errorState = awaitItem()
            assertThat(errorState.showPasswordManagerError).isTrue()
            assertThat(errorState.setupState).isEqualTo(SetupState.Created(A_RECOVERY_KEY))
            errorState.eventSink(SecureBackupSetupEvent.DismissDialog)
            assertThat(awaitItem().showPasswordManagerError).isFalse()
        }
    }

    @Test
    fun `present - finishing replaces a key saved before`() = runTest {
        val encryptionService = FakeEncryptionService()
        // Failures are ignored, the new key is already active.
        val saveRecoveryKeyResult = lambdaRecorder<String, Result<Unit>> { Result.failure(RecoveryKeyPasswordManagerException.Failed()) }
        val presenter = createSecureBackupSetupPresenter(
            encryptionService = encryptionService,
            passwordManager = FakeRecoveryKeyPasswordManager(
                hasSavedRecoveryKeyResult = { true },
                saveRecoveryKeyResult = saveRecoveryKeyResult,
            ),
        )
        moleculeFlow(RecompositionMode.Immediate) {
            presenter.present()
        }.test {
            val createdState = createKey(encryptionService)
            createdState.eventSink(SecureBackupSetupEvent.Done)
            val confirmationState = awaitItem()
            assertThat(confirmationState.showSaveConfirmationDialog).isTrue()
            confirmationState.eventSink(SecureBackupSetupEvent.Finish)
            assertThat(awaitItem().showSaveConfirmationDialog).isFalse()
            val finishedState = awaitItem()
            assertThat(finishedState.isFinished).isTrue()
            assertThat(finishedState.showPasswordManagerError).isFalse()
            saveRecoveryKeyResult.assertions().isCalledOnce().with(value(A_RECOVERY_KEY))
        }
    }

    @Test
    fun `present - finishing without a key saved before doesn't save`() = runTest {
        val encryptionService = FakeEncryptionService()
        val presenter = createSecureBackupSetupPresenter(
            encryptionService = encryptionService,
            passwordManager = FakeRecoveryKeyPasswordManager(hasSavedRecoveryKeyResult = { false }),
        )
        moleculeFlow(RecompositionMode.Immediate) {
            presenter.present()
        }.test {
            createKey(encryptionService).eventSink(SecureBackupSetupEvent.RecoveryKeyHasBeenSaved)
            awaitItem().eventSink(SecureBackupSetupEvent.Finish)
            assertThat(awaitItem().isFinished).isTrue()
        }
    }

    @Test
    fun `present - finishing with the password manager disabled doesn't save`() = runTest {
        val encryptionService = FakeEncryptionService()
        val presenter = createSecureBackupSetupPresenter(
            encryptionService = encryptionService,
            passwordManager = FakeRecoveryKeyPasswordManager(isEnabled = false),
        )
        moleculeFlow(RecompositionMode.Immediate) {
            presenter.present()
        }.test {
            createKey(encryptionService).eventSink(SecureBackupSetupEvent.RecoveryKeyHasBeenSaved)
            awaitItem().eventSink(SecureBackupSetupEvent.Finish)
            assertThat(awaitItem().isFinished).isTrue()
        }
    }

    private suspend fun ReceiveTurbine<SecureBackupSetupState>.createKey(
        encryptionService: FakeEncryptionService,
    ): SecureBackupSetupState {
        awaitItem().eventSink(SecureBackupSetupEvent.CreateRecoveryKey)
        skipItems(1)
        encryptionService.emitEnableRecoveryProgress(EnableRecoveryProgress.Done(A_RECOVERY_KEY))
        return awaitItem()
    }

    private fun createSecureBackupSetupPresenter(
        isChangeRecoveryKeyUserStory: Boolean = false,
        encryptionService: EncryptionService = FakeEncryptionService(
            enableRecoveryLambda = { _, _ -> Result.success("") },
        ),
        clipboardHelper: ClipboardHelper = FakeClipboardHelper(),
        toastHelper: ToastHelper = FakeToastHelper(),
        passwordManager: RecoveryKeyPasswordManager = FakeRecoveryKeyPasswordManager(),
    ): SecureBackupSetupPresenter {
        return SecureBackupSetupPresenter(
            isChangeRecoveryKeyUserStory = isChangeRecoveryKeyUserStory,
            stateMachine = SecureBackupSetupStateMachine(),
            encryptionService = encryptionService,
            clipboardHelper = clipboardHelper,
            toastHelper = toastHelper,
            passwordManager = passwordManager,
        )
    }
}
