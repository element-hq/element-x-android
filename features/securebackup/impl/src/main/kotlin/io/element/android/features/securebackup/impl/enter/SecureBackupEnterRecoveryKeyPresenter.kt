/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.securebackup.impl.enter

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import dev.zacsweers.metro.Inject
import io.element.android.features.securebackup.impl.passwordmanager.PasswordManagerError
import io.element.android.features.securebackup.impl.passwordmanager.RecoveryKeyPasswordManager
import io.element.android.features.securebackup.impl.passwordmanager.toPasswordManagerError
import io.element.android.features.securebackup.impl.setup.views.RecoveryKeyUserStory
import io.element.android.features.securebackup.impl.setup.views.RecoveryKeyViewState
import io.element.android.features.securebackup.impl.tools.RecoveryKeyInputTransformation
import io.element.android.features.securebackup.impl.tools.RecoveryKeyTools
import io.element.android.libraries.architecture.AsyncAction
import io.element.android.libraries.architecture.Presenter
import io.element.android.libraries.architecture.runCatchingUpdatingState
import io.element.android.libraries.matrix.api.encryption.EncryptionService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@Inject
class SecureBackupEnterRecoveryKeyPresenter(
    private val encryptionService: EncryptionService,
    private val recoveryKeyTools: RecoveryKeyTools,
    private val passwordManager: RecoveryKeyPasswordManager,
) : Presenter<SecureBackupEnterRecoveryKeyState> {
    @Composable
    override fun present(): SecureBackupEnterRecoveryKeyState {
        val isPasswordManagerEnabled by passwordManager.isEnabled.collectAsState()
        val coroutineScope = rememberCoroutineScope()
        var displayRecoveryKeyFieldContents by rememberSaveable {
            mutableStateOf(false)
        }
        // Note: not using rememberTextFieldState() to avoid saving the recovery key in the saved instance state
        val recoveryKey = remember { TextFieldState() }
        val recoveryKeyInputTransformation = remember { RecoveryKeyInputTransformation(recoveryKeyTools) }
        val submitAction: MutableState<AsyncAction<Unit>> = remember {
            mutableStateOf(AsyncAction.Uninitialized)
        }
        var passwordManagerError by remember { mutableStateOf<PasswordManagerError?>(null) }
        val passwordManagerClient = passwordManager.rememberClient()

        fun fillFromPasswordManager() = coroutineScope.launch {
            passwordManagerClient.fetchRecoveryKey().fold(
                onSuccess = { key ->
                    val filledKey = key.withoutSpacesIfValid()
                    recoveryKey.setTextAndPlaceCursorAtEnd(filledKey)
                    recover(filledKey, submitAction)
                },
                onFailure = { passwordManagerError = it.toPasswordManagerError() }
            )
        }

        fun handleEvent(event: SecureBackupEnterRecoveryKeyEvent) {
            when (event) {
                SecureBackupEnterRecoveryKeyEvent.ClearDialog -> {
                    submitAction.value = AsyncAction.Uninitialized
                    passwordManagerError = null
                }
                SecureBackupEnterRecoveryKeyEvent.Submit -> {
                    // No need to remove the spaces, the SDK will do it.
                    coroutineScope.submitRecoveryKey(recoveryKey.text.toString(), submitAction)
                }
                SecureBackupEnterRecoveryKeyEvent.FillFromPasswordManager -> {
                    fillFromPasswordManager()
                }
                is SecureBackupEnterRecoveryKeyEvent.ChangeRecoveryKeyFieldContentsVisibility -> {
                    displayRecoveryKeyFieldContents = event.visible
                }
            }
        }

        val recoveryKeyText = recoveryKey.text.toString()
        return SecureBackupEnterRecoveryKeyState(
            recoveryKey = recoveryKey,
            recoveryKeyInputTransformation = recoveryKeyInputTransformation,
            recoveryKeyViewState = RecoveryKeyViewState(
                recoveryKeyUserStory = RecoveryKeyUserStory.Enter,
                formattedRecoveryKey = recoveryKeyText,
                displayTextFieldContents = displayRecoveryKeyFieldContents,
                inProgress = submitAction.value.isLoading(),
            ),
            isSubmitEnabled = recoveryKeyText.isNotEmpty() && submitAction.value.isUninitialized(),
            submitAction = submitAction.value,
            canFillFromPasswordManager = isPasswordManagerEnabled,
            passwordManagerError = passwordManagerError,
            eventSink = ::handleEvent,
        )
    }

    // Like RecoveryKeyInputTransformation does for a pasted key, which doesn't apply to text set by the presenter.
    private fun String.withoutSpacesIfValid(): String {
        return if (recoveryKeyTools.isRecoveryKeyFormatValid(this)) replace("\\s+".toRegex(), "") else this
    }

    private fun CoroutineScope.submitRecoveryKey(
        recoveryKey: String,
        action: MutableState<AsyncAction<Unit>>
    ) = launch {
        recover(recoveryKey, action)
    }

    private suspend fun recover(
        recoveryKey: String,
        action: MutableState<AsyncAction<Unit>>
    ) {
        suspend {
            encryptionService.recover(recoveryKey).getOrThrow()
        }.runCatchingUpdatingState(action)
    }
}
