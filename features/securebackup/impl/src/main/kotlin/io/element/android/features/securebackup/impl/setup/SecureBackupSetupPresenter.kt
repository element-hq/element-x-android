/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

@file:OptIn(ExperimentalCoroutinesApi::class)

package io.element.android.features.securebackup.impl.setup

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.freeletics.flowredux.compose.StateAndDispatch
import com.freeletics.flowredux.compose.rememberStateAndDispatch
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import io.element.android.features.securebackup.impl.R
import io.element.android.features.securebackup.impl.loggerTagSetup
import io.element.android.features.securebackup.impl.passwordmanager.RecoveryKeyPasswordManager
import io.element.android.features.securebackup.impl.passwordmanager.RecoveryKeyPasswordManagerException
import io.element.android.features.securebackup.impl.setup.views.RecoveryKeyUserStory
import io.element.android.features.securebackup.impl.setup.views.RecoveryKeyViewState
import io.element.android.libraries.androidutils.clipboard.ClipboardHelper
import io.element.android.libraries.androidutils.toast.ToastHelper
import io.element.android.libraries.architecture.Presenter
import io.element.android.libraries.matrix.api.encryption.EnableRecoveryProgress
import io.element.android.libraries.matrix.api.encryption.EncryptionService
import io.element.android.libraries.matrix.api.exception.isNetworkError
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import timber.log.Timber

@AssistedInject
class SecureBackupSetupPresenter(
    @Assisted private val isChangeRecoveryKeyUserStory: Boolean,
    private val stateMachine: SecureBackupSetupStateMachine,
    private val encryptionService: EncryptionService,
    private val clipboardHelper: ClipboardHelper,
    private val toastHelper: ToastHelper,
    private val passwordManager: RecoveryKeyPasswordManager,
) : Presenter<SecureBackupSetupState> {
    @AssistedFactory
    interface Factory {
        fun create(isChangeRecoveryKeyUserStory: Boolean): SecureBackupSetupPresenter
    }

    @Composable
    override fun present(): SecureBackupSetupState {
        val isPasswordManagerEnabled by passwordManager.isEnabled.collectAsState()
        val coroutineScope = rememberCoroutineScope()
        val stateAndDispatch = stateMachine.rememberStateAndDispatch()
        val setupState by remember {
            derivedStateOf { stateAndDispatch.state.value.toSetupState() }
        }
        var showSaveConfirmationDialog by remember { mutableStateOf(false) }
        var showPasswordManagerError by remember { mutableStateOf(false) }
        var hasSavedNewKeyToPasswordManager by remember { mutableStateOf(false) }
        var isFinishing by remember { mutableStateOf(false) }
        var isFinished by remember { mutableStateOf(false) }
        val passwordManagerClient = passwordManager.rememberClient()

        fun saveToPasswordManager(recoveryKey: String) = coroutineScope.launch {
            passwordManagerClient.saveRecoveryKey(recoveryKey).fold(
                onSuccess = {
                    hasSavedNewKeyToPasswordManager = true
                    stateAndDispatch.dispatchAction(SecureBackupSetupStateMachine.Event.UserSavedKey)
                },
                onFailure = {
                    showPasswordManagerError = it !is RecoveryKeyPasswordManagerException.Cancelled
                }
            )
        }

        fun finish(recoveryKey: String) = coroutineScope.launch {
            // Replace the key the user saved before, as it no longer works.
            if (passwordManager.isEnabled.value && !hasSavedNewKeyToPasswordManager && passwordManager.hasSavedRecoveryKey()) {
                // The new key is already active, so a failure only matters to the logs, which the client writes.
                passwordManagerClient.saveRecoveryKey(recoveryKey)
            }
            isFinished = true
        }

        fun handleEvent(event: SecureBackupSetupEvent) {
            when (event) {
                SecureBackupSetupEvent.CreateRecoveryKey -> {
                    coroutineScope.createOrChangeRecoveryKey(stateAndDispatch)
                }
                SecureBackupSetupEvent.RecoveryKeyHasBeenSaved ->
                    stateAndDispatch.dispatchAction(SecureBackupSetupStateMachine.Event.UserSavedKey)
                SecureBackupSetupEvent.CopyRecoveryKey -> {
                    val recoveryKey = setupState.recoveryKey() ?: return
                    clipboardHelper.copyPlainText(recoveryKey, isSensitive = true) {
                        toastHelper.show(R.string.screen_recovery_key_copied_to_clipboard)
                    }
                    stateAndDispatch.dispatchAction(SecureBackupSetupStateMachine.Event.UserSavedKey)
                }
                SecureBackupSetupEvent.SaveToPasswordManager -> {
                    val recoveryKey = setupState.recoveryKey() ?: return
                    saveToPasswordManager(recoveryKey)
                }
                SecureBackupSetupEvent.DismissDialog -> {
                    showSaveConfirmationDialog = false
                    showPasswordManagerError = false
                    stateAndDispatch.dispatchAction(SecureBackupSetupStateMachine.Event.ClearError)
                }
                SecureBackupSetupEvent.Done -> {
                    showSaveConfirmationDialog = true
                }
                SecureBackupSetupEvent.Finish -> {
                    val recoveryKey = setupState.recoveryKey() ?: return
                    if (isFinishing) return
                    isFinishing = true
                    showSaveConfirmationDialog = false
                    finish(recoveryKey)
                }
            }
        }

        val recoveryKeyViewState = RecoveryKeyViewState(
            recoveryKeyUserStory = if (isChangeRecoveryKeyUserStory) RecoveryKeyUserStory.Change else RecoveryKeyUserStory.Setup,
            formattedRecoveryKey = setupState.recoveryKey(),
            displayTextFieldContents = true,
            inProgress = setupState is SetupState.Creating,
        )

        return SecureBackupSetupState(
            isChangeRecoveryKeyUserStory = isChangeRecoveryKeyUserStory,
            recoveryKeyViewState = recoveryKeyViewState,
            setupState = setupState,
            showSaveConfirmationDialog = showSaveConfirmationDialog,
            canSaveToPasswordManager = isPasswordManagerEnabled,
            showPasswordManagerError = showPasswordManagerError,
            isFinished = isFinished,
            eventSink = ::handleEvent,
        )
    }

    private fun SecureBackupSetupStateMachine.State?.toSetupState(): SetupState {
        return when (this) {
            null,
            SecureBackupSetupStateMachine.State.Initial -> SetupState.Init
            SecureBackupSetupStateMachine.State.CreatingKey -> SetupState.Creating
            is SecureBackupSetupStateMachine.State.KeyCreated -> SetupState.Created(formattedRecoveryKey = key)
            is SecureBackupSetupStateMachine.State.KeyCreatedAndSaved -> SetupState.CreatedAndSaved(formattedRecoveryKey = key)
            is SecureBackupSetupStateMachine.State.Error -> SetupState.Error(errorType = exception.toSetupErrorType())
        }
    }

    private fun Exception.toSetupErrorType(): SetupErrorType {
        return if (isNetworkError()) {
            SetupErrorType.Network
        } else {
            SetupErrorType.Unknown
        }
    }

    private fun CoroutineScope.createOrChangeRecoveryKey(
        stateAndDispatch: StateAndDispatch<SecureBackupSetupStateMachine.State, SecureBackupSetupStateMachine.Event>
    ) = launch {
        stateAndDispatch.dispatchAction(SecureBackupSetupStateMachine.Event.UserCreatesKey)
        if (isChangeRecoveryKeyUserStory) {
            Timber.tag(loggerTagSetup.value).d("Calling encryptionService.resetRecoveryKey()")
            encryptionService.resetRecoveryKey().fold(
                onSuccess = {
                    stateAndDispatch.dispatchAction(SecureBackupSetupStateMachine.Event.SdkHasCreatedKey(it))
                },
                onFailure = {
                    Timber.tag(loggerTagSetup.value).e(it, "Failed to reset recovery key")
                    if (it is Exception) {
                        stateAndDispatch.dispatchAction(SecureBackupSetupStateMachine.Event.SdkError(it))
                    }
                }
            )
        } else {
            observeEncryptionService(stateAndDispatch)
            Timber.tag(loggerTagSetup.value).d("Calling encryptionService.enableRecovery()")
            encryptionService.enableRecovery(waitForBackupsToUpload = false).onFailure {
                Timber.tag(loggerTagSetup.value).e(it, "Failed to enable recovery")
                if (it is Exception) {
                    stateAndDispatch.dispatchAction(SecureBackupSetupStateMachine.Event.SdkError(it))
                }
            }
        }
    }

    private fun CoroutineScope.observeEncryptionService(
        stateAndDispatch: StateAndDispatch<SecureBackupSetupStateMachine.State, SecureBackupSetupStateMachine.Event>
    ) = launch {
        encryptionService.enableRecoveryProgressStateFlow.collect { enableRecoveryProgress ->
            Timber.tag(loggerTagSetup.value).d("New enableRecoveryProgress: ${enableRecoveryProgress.javaClass.simpleName}")
            when (enableRecoveryProgress) {
                is EnableRecoveryProgress.Starting,
                is EnableRecoveryProgress.CreatingBackup,
                is EnableRecoveryProgress.CreatingRecoveryKey,
                is EnableRecoveryProgress.BackingUp,
                is EnableRecoveryProgress.RoomKeyUploadError -> Unit
                is EnableRecoveryProgress.Done ->
                    stateAndDispatch.dispatchAction(SecureBackupSetupStateMachine.Event.SdkHasCreatedKey(enableRecoveryProgress.recoveryKey))
            }
        }
    }
}
