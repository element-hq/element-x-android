/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.lockscreen.impl.unlock

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import io.element.android.features.lockscreen.impl.biometric.BiometricAuthenticator
import io.element.android.features.lockscreen.impl.biometric.BiometricAuthenticatorManager
import io.element.android.features.lockscreen.impl.pin.PinCodeManager
import io.element.android.features.lockscreen.impl.pin.model.PinEntry
import io.element.android.features.lockscreen.impl.unlock.keypad.PinKeypadModel
import io.element.android.features.logout.api.LogoutUseCase
import io.element.android.libraries.architecture.AsyncAction
import io.element.android.libraries.architecture.AsyncData
import io.element.android.libraries.architecture.Presenter
import io.element.android.libraries.architecture.map
import io.element.android.libraries.architecture.runCatchingUpdatingState
import io.element.android.libraries.core.bool.orFalse
import io.element.android.libraries.di.annotations.AppCoroutineScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@AssistedInject
class PinUnlockPresenter(
    @Assisted private val forDeviceUnlock: Boolean,
    private val pinCodeManager: PinCodeManager,
    private val biometricAuthenticatorManager: BiometricAuthenticatorManager,
    private val logoutUseCase: LogoutUseCase,
    @AppCoroutineScope
    private val coroutineScope: CoroutineScope,
) : Presenter<PinUnlockState> {
    @AssistedFactory
    interface Factory {
        fun create(forDeviceUnlock: Boolean): PinUnlockPresenter
    }

    @Composable
    override fun present(): PinUnlockState {
        // Empty PinEntry, with the size of the pin code, once known
        val emptyPinEntryState = remember {
            mutableStateOf<AsyncData<PinEntry>>(AsyncData.Uninitialized)
        }
        // Note: do not use rememberTextFieldState, we do not want the PIN to be saved in the instance state.
        val pinTextFieldState = remember { TextFieldState() }
        fun currentPinEntry() = emptyPinEntryState.value.map { it.fillWith(pinTextFieldState.text.toString()) }
        val pinEntry = currentPinEntry()
        var remainingAttempts by remember {
            mutableStateOf<AsyncData<Int>>(AsyncData.Uninitialized)
        }
        var showWrongPinTitle by rememberSaveable {
            mutableStateOf(false)
        }
        var showSignOutPrompt by rememberSaveable {
            mutableStateOf(false)
        }
        val signOutAction = remember {
            mutableStateOf<AsyncAction<Unit>>(AsyncAction.Uninitialized)
        }
        var biometricUnlockResult by remember {
            mutableStateOf<BiometricAuthenticator.AuthenticationResult?>(null)
        }
        var pinVerified by remember { mutableStateOf(false) }
        var biometricRequested by remember { mutableStateOf(false) }
        val biometricUnlock = biometricAuthenticatorManager.rememberUnlockBiometricAuthenticator()
        if (biometricRequested && biometricUnlock.isActive) {
            LaunchedEffect(biometricUnlock) {
                biometricUnlock.setup()
                biometricUnlockResult = biometricUnlock.authenticate()
                biometricRequested = false
            }
        }
        LaunchedEffect(Unit) {
            suspend {
                val pinCodeSize = pinCodeManager.getPinCodeSize()
                if (pinCodeSize == null) {
                    // No pin code set, deleted store? Force sign out
                    showSignOutPrompt = true
                    error("No pin code size found")
                } else {
                    PinEntry.createEmpty(pinCodeSize)
                }
            }.runCatchingUpdatingState(emptyPinEntryState)
        }

        LaunchedEffect(pinEntry) {
            if (pinEntry.isComplete()) {
                pinVerified = pinCodeManager.verifyPinCode(pinEntry.toText())
                if (!pinVerified) {
                    pinTextFieldState.clearText()
                    showWrongPinTitle = true
                }
            }
            val remainingAttemptsNumber = pinCodeManager.getRemainingPinCodeAttemptsNumber()
            remainingAttempts = AsyncData.Success(remainingAttemptsNumber)
            if (remainingAttemptsNumber == 0) {
                showSignOutPrompt = true
            }
        }

        fun handleEvent(event: PinUnlockEvent) {
            when (event) {
                is PinUnlockEvent.OnPinKeypadPressed -> {
                    // Do not use `pinEntry` here, it may be outdated if several events are received before the next recomposition
                    currentPinEntry().process(event.pinKeypadModel)?.let { newPinEntry ->
                        pinTextFieldState.setTextAndPlaceCursorAtEnd(newPinEntry.toText())
                    }
                }
                PinUnlockEvent.OnForgetPin -> showSignOutPrompt = true
                PinUnlockEvent.ClearSignOutPrompt -> showSignOutPrompt = false
                PinUnlockEvent.SignOut -> {
                    if (showSignOutPrompt) {
                        showSignOutPrompt = false
                        coroutineScope.signOut(signOutAction)
                    }
                }
                PinUnlockEvent.OnUseBiometric -> biometricRequested = true
                PinUnlockEvent.ClearBiometricError -> {
                    biometricUnlockResult = null
                }
            }
        }
        return PinUnlockState(
            canNavigateBack = forDeviceUnlock,
            pinTextFieldState = pinTextFieldState,
            pinEntry = pinEntry,
            showWrongPinTitle = showWrongPinTitle,
            remainingAttempts = remainingAttempts,
            showSignOutPrompt = showSignOutPrompt,
            signOutAction = signOutAction.value,
            showBiometricUnlock = biometricUnlock.isActive,
            biometricUnlockResult = biometricUnlockResult,
            isUnlocked = pinVerified || biometricUnlockResult is BiometricAuthenticator.AuthenticationResult.Success,
            eventSink = ::handleEvent,
        )
    }

    private fun AsyncData<PinEntry>.isComplete(): Boolean {
        return dataOrNull()?.isComplete().orFalse()
    }

    private fun AsyncData<PinEntry>.toText(): String {
        return dataOrNull()?.toText().orEmpty()
    }

    private fun AsyncData<PinEntry>.process(pinKeypadModel: PinKeypadModel): PinEntry? {
        val data = dataOrNull() ?: return null
        return when (pinKeypadModel) {
            PinKeypadModel.Back -> data.deleteLast()
            is PinKeypadModel.Number -> data.addDigit(pinKeypadModel.number)
            PinKeypadModel.Empty -> data
        }
    }

    private fun CoroutineScope.signOut(signOutAction: MutableState<AsyncAction<Unit>>) = launch {
        suspend {
            logoutUseCase.logoutAll(ignoreSdkError = true)
        }.runCatchingUpdatingState(signOutAction)
    }
}
