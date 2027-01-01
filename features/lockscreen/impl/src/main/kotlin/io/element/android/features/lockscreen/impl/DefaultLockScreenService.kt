/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.lockscreen.impl

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.SingleIn
import io.element.android.features.lockscreen.api.LockScreenLockState
import io.element.android.features.lockscreen.api.LockScreenService
import io.element.android.features.lockscreen.impl.biometric.BiometricAuthenticatorManager
import io.element.android.features.lockscreen.impl.biometric.DefaultBiometricUnlockCallback
import io.element.android.features.lockscreen.impl.pin.PinCodeManager
import io.element.android.features.lockscreen.impl.storage.LockScreenStore
import io.element.android.libraries.di.annotations.AppCoroutineScope
import io.element.android.libraries.sessionstorage.api.observer.SessionListener
import io.element.android.libraries.sessionstorage.api.observer.SessionObserver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
class DefaultLockScreenService(
    private val lockScreenConfig: LockScreenConfig,
    private val lockScreenStore: LockScreenStore,
    private val pinCodeManager: PinCodeManager,
    @AppCoroutineScope
    private val coroutineScope: CoroutineScope,
    private val sessionObserver: SessionObserver,
    private val biometricAuthenticatorManager: BiometricAuthenticatorManager,
) : LockScreenService {
    private val _lockState = MutableStateFlow<LockScreenLockState>(LockScreenLockState.Checking)
    override val lockState = _lockState.asStateFlow()

    private var hiddenAtMillis: Long? = null
    private val pinSetup = pinCodeManager.hasPinCode()
        .onEach { hasPin ->
            if (hasPin) {
                _lockState.compareAndSet(LockScreenLockState.Checking, LockScreenLockState.Locked())
            } else {
                hiddenAtMillis = null
                _lockState.value = LockScreenLockState.Unlocked
            }
        }
        .stateIn(coroutineScope, SharingStarted.Eagerly, null)

    init {
        biometricAuthenticatorManager.addCallback(object : DefaultBiometricUnlockCallback() {
            override fun onBiometricAuthenticationSuccess() {
                coroutineScope.launch {
                    lockScreenStore.resetCounter()
                }
            }
        })
        observeSessionsState()
    }

    /**
     * Makes sure to delete the pin code when the last session is deleted.
     */
    private fun observeSessionsState() {
        sessionObserver.addListener(object : SessionListener {
            override suspend fun onSessionDeleted(userId: String, wasLastSession: Boolean) {
                if (wasLastSession) {
                    pinCodeManager.deletePinCode()
                    biometricAuthenticatorManager.disable()
                }
            }
        })
    }

    internal fun unlock(request: LockScreenLockState.Locked) {
        _lockState.compareAndSet(request, LockScreenLockState.Unlocked)
    }

    override fun onAppObscured(elapsedRealtime: Long) {
        if (pinSetup.value == true && lockState.value == LockScreenLockState.Unlocked) {
            hiddenAtMillis = elapsedRealtime
            _lockState.value = LockScreenLockState.Obscured
        }
    }

    override fun onAppHidden(elapsedRealtime: Long) {
        if (pinSetup.value != true) return
        val locked = lockState.value is LockScreenLockState.Locked
        if (!locked && lockTimeout() == Duration.ZERO) {
            hiddenAtMillis = null
            _lockState.value = LockScreenLockState.Locked()
        } else {
            if (hiddenAtMillis == null) hiddenAtMillis = elapsedRealtime
            if (!locked) _lockState.value = LockScreenLockState.Hidden
        }
    }

    override fun cancelPendingLeave() {
        if (lockState.value == LockScreenLockState.Obscured) {
            hiddenAtMillis = null
            _lockState.value = LockScreenLockState.Unlocked
        }
    }

    override fun onAppVisible(elapsedRealtime: Long) {
        val hiddenAt = hiddenAtMillis ?: return
        hiddenAtMillis = null
        if ((elapsedRealtime - hiddenAt).milliseconds >= lockTimeout()) {
            _lockState.value = LockScreenLockState.Locked()
        } else if (lockState.value !is LockScreenLockState.Locked) {
            _lockState.value = LockScreenLockState.Unlocked
        }
    }

    private fun lockTimeout(): Duration {
        val saved = lockScreenStore.lockTimeout.value ?: return Duration.ZERO
        val pending = lockScreenStore.pendingLockTimeout.value ?: return saved
        return minOf(saved, pending)
    }

    override fun isPinSetup(): Flow<Boolean> {
        return pinSetup.filterNotNull()
    }

    override fun isSetupRequired(): Flow<Boolean> {
        return isPinSetup().map { isPinSetup ->
            !isPinSetup && lockScreenConfig.isPinMandatory
        }
    }
}
