/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.lockscreen.impl.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import dev.zacsweers.metro.Inject
import io.element.android.features.lockscreen.impl.LockScreenConfig
import io.element.android.features.lockscreen.impl.biometric.BiometricAuthenticator
import io.element.android.features.lockscreen.impl.biometric.BiometricAuthenticatorManager
import io.element.android.features.lockscreen.impl.pin.PinCodeManager
import io.element.android.features.lockscreen.impl.storage.LockScreenStore
import io.element.android.libraries.architecture.Presenter
import io.element.android.libraries.core.extensions.runCatchingExceptions
import io.element.android.libraries.di.annotations.AppCoroutineScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

@Inject
class LockScreenSettingsPresenter(
    private val lockScreenConfig: LockScreenConfig,
    private val pinCodeManager: PinCodeManager,
    private val lockScreenStore: LockScreenStore,
    private val biometricAuthenticatorManager: BiometricAuthenticatorManager,
    @AppCoroutineScope
    private val coroutineScope: CoroutineScope,
) : Presenter<LockScreenSettingsState> {
    @Composable
    override fun present(): LockScreenSettingsState {
        val hasPinCode by remember { pinCodeManager.hasPinCode() }.collectAsState(initial = false)
        val isBiometricEnabled by remember { lockScreenStore.isBiometricUnlockAllowed() }.collectAsState(initial = false)
        var dialog by rememberSaveable { mutableStateOf<LockScreenSettingsDialog?>(null) }
        val timeout by lockScreenStore.lockTimeout.collectAsState()
        val pendingTimeout by lockScreenStore.pendingLockTimeout.collectAsState()
        val biometricUnlock = biometricAuthenticatorManager.rememberConfirmBiometricAuthenticator()

        fun handleEvent(event: LockScreenSettingsEvent) {
            when (event) {
                LockScreenSettingsEvent.OnLockTimeout -> dialog = LockScreenSettingsDialog.SelectTimeout
                LockScreenSettingsEvent.OnCustomTimeout -> dialog = LockScreenSettingsDialog.CustomTimeout
                LockScreenSettingsEvent.DismissDialog -> {
                    dialog = if (dialog == LockScreenSettingsDialog.CustomTimeout) LockScreenSettingsDialog.SelectTimeout else null
                }
                is LockScreenSettingsEvent.SetTimeout -> {
                    dialog = null
                    if (event.timeout == timeout || pendingTimeout != null) return
                    coroutineScope.launch(start = CoroutineStart.UNDISPATCHED) {
                        runCatchingExceptions { lockScreenStore.setLockTimeout(event.timeout) }
                            .onFailure { dialog = LockScreenSettingsDialog.TimeoutError }
                    }
                }
                LockScreenSettingsEvent.OnRemovePin -> dialog = LockScreenSettingsDialog.RemovePin
                LockScreenSettingsEvent.ConfirmRemovePin -> {
                    if (dialog != LockScreenSettingsDialog.RemovePin) return
                    dialog = null
                    coroutineScope.launch {
                        pinCodeManager.deletePinCode()
                        biometricAuthenticatorManager.disable()
                    }
                }
                LockScreenSettingsEvent.ToggleBiometricAllowed -> {
                    coroutineScope.launch {
                        if (!isBiometricEnabled) {
                            biometricUnlock.setup()
                            if (biometricUnlock.authenticate() == BiometricAuthenticator.AuthenticationResult.Success) {
                                lockScreenStore.setIsBiometricUnlockAllowed(true)
                            }
                        } else {
                            lockScreenStore.setIsBiometricUnlockAllowed(false)
                        }
                    }
                }
            }
        }

        return LockScreenSettingsState(
            timeout = timeout,
            defaultTimeout = lockScreenConfig.gracePeriod,
            dialog = dialog,
            isSavingTimeout = pendingTimeout != null,
            showRemovePinOption = !lockScreenConfig.isPinMandatory && hasPinCode,
            isBiometricEnabled = isBiometricEnabled,
            showToggleBiometric = biometricAuthenticatorManager.isDeviceSecured,
            eventSink = ::handleEvent,
        )
    }
}
