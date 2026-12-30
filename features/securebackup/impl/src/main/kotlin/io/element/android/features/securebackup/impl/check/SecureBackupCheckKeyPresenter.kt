/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.securebackup.impl.check

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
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
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

@Inject
class SecureBackupCheckKeyPresenter(
    private val encryptionService: EncryptionService,
    private val recoveryKeyTools: RecoveryKeyTools,
    private val passwordManager: RecoveryKeyPasswordManager,
) : Presenter<SecureBackupCheckKeyState> {
    @Composable
    override fun present(): SecureBackupCheckKeyState {
        val isPasswordManagerEnabled by passwordManager.isEnabled.collectAsState()
        val coroutineScope = rememberCoroutineScope()
        var displayRecoveryKeyFieldContents by rememberSaveable { mutableStateOf(false) }
        // Note: not using rememberTextFieldState() to avoid saving the recovery key in the saved instance state
        val recoveryKey = remember { TextFieldState() }
        val submitAction: MutableState<AsyncAction<Unit>> = remember { mutableStateOf(AsyncAction.Uninitialized) }
        var passwordManagerError by remember { mutableStateOf<PasswordManagerError?>(null) }
        val passwordManagerClient = passwordManager.rememberClient()
        // The key filled from the password manager is checked straight away: setting it isn't a new attempt.
        val checkedKey = remember { mutableStateOf<String?>(null) }
        val recoveryKeyInputTransformation = remember { RecoveryKeyInputTransformation(recoveryKeyTools) }
        LaunchedEffect(recoveryKey) {
            snapshotFlow { recoveryKey.text.toString() }
                .drop(1)
                .collect { text ->
                    // Typing again is a new attempt.
                    if (submitAction.value.isFailure() && text != checkedKey.value) {
                        submitAction.value = AsyncAction.Uninitialized
                    }
                }
        }

        fun fillFromPasswordManager() = coroutineScope.launch {
            passwordManagerClient.fetchRecoveryKey().fold(
                onSuccess = { key ->
                    val filledKey = key.withoutSpacesIfValid()
                    checkedKey.value = filledKey
                    recoveryKey.setTextAndPlaceCursorAtEnd(filledKey)
                    checkKey(filledKey, submitAction)
                },
                onFailure = { passwordManagerError = it.toPasswordManagerError() },
            )
        }

        fun handleEvent(event: SecureBackupCheckKeyEvent) {
            when (event) {
                is SecureBackupCheckKeyEvent.ChangeRecoveryKeyFieldContentsVisibility -> {
                    displayRecoveryKeyFieldContents = event.visible
                }
                SecureBackupCheckKeyEvent.FillFromPasswordManager -> fillFromPasswordManager()
                SecureBackupCheckKeyEvent.DismissPasswordManagerError -> passwordManagerError = null
                SecureBackupCheckKeyEvent.Submit -> {
                    // No need to remove the spaces, the SDK will do it.
                    coroutineScope.checkRecoveryKey(recoveryKey.text.toString(), submitAction)
                }
            }
        }

        val recoveryKeyText = recoveryKey.text.toString()
        return SecureBackupCheckKeyState(
            recoveryKey = recoveryKey,
            recoveryKeyInputTransformation = recoveryKeyInputTransformation,
            recoveryKeyViewState = RecoveryKeyViewState(
                recoveryKeyUserStory = RecoveryKeyUserStory.Enter,
                formattedRecoveryKey = recoveryKeyText,
                displayTextFieldContents = displayRecoveryKeyFieldContents,
                inProgress = submitAction.value.isLoading(),
            ),
            isSubmitEnabled = recoveryKeyText.isNotEmpty() && submitAction.value.isUninitialized(),
            isKeyIncorrect = submitAction.value.isFailure(),
            isCompleted = submitAction.value.isSuccess(),
            canFillFromPasswordManager = isPasswordManagerEnabled,
            passwordManagerError = passwordManagerError,
            eventSink = ::handleEvent,
        )
    }

    // The SDK has no way to only verify a recovery key, so it is checked the way it is used to get back into the account.
    private fun CoroutineScope.checkRecoveryKey(
        recoveryKey: String,
        action: MutableState<AsyncAction<Unit>>,
    ) = launch {
        checkKey(recoveryKey, action)
    }

    private suspend fun checkKey(recoveryKey: String, action: MutableState<AsyncAction<Unit>>) {
        suspend {
            encryptionService.recover(recoveryKey).getOrThrow()
        }.runCatchingUpdatingState(action)
    }

    // Like RecoveryKeyInputTransformation does for a pasted key, which doesn't apply to text set by the presenter.
    private fun String.withoutSpacesIfValid(): String {
        return if (recoveryKeyTools.isRecoveryKeyFormatValid(this)) replace("\\s+".toRegex(), "") else this
    }
}
