/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.lockscreen.impl.storage

import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.SingleIn
import io.element.android.features.lockscreen.impl.LockScreenConfig
import io.element.android.libraries.di.annotations.AppCoroutineScope
import io.element.android.libraries.preferences.api.store.PreferenceDataStoreFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
class PreferencesLockScreenStore(
    preferenceDataStoreFactory: PreferenceDataStoreFactory,
    private val lockScreenConfig: LockScreenConfig,
    @AppCoroutineScope coroutineScope: CoroutineScope,
) : LockScreenStore {
    private val dataStore = preferenceDataStoreFactory.create("pin_code_store")

    private val pinCodeKey = stringPreferencesKey("encoded_pin_code")
    private val remainingAttemptsKey = intPreferencesKey("remaining_pin_code_attempts")
    private val biometricUnlockKey = booleanPreferencesKey("biometric_unlock_enabled")
    private val lockTimeoutKey = longPreferencesKey("lock_timeout_seconds")

    private val timeoutMutex = Mutex()
    private val _pendingLockTimeout = MutableStateFlow<Duration?>(null)
    override val pendingLockTimeout = _pendingLockTimeout.asStateFlow()
    override val lockTimeout = dataStore.data.map { preferences ->
        preferences[lockTimeoutKey]?.seconds ?: lockScreenConfig.gracePeriod
    }.stateIn(coroutineScope, SharingStarted.Eagerly, null)

    override suspend fun setLockTimeout(timeout: Duration) {
        timeoutMutex.withLock {
            _pendingLockTimeout.value = timeout
            try {
                val saved = dataStore.edit { preferences ->
                    if (pinCodeKey in preferences) preferences[lockTimeoutKey] = timeout.inWholeSeconds
                }[lockTimeoutKey]?.seconds ?: return
                lockTimeout.first { it == saved }
            } finally {
                _pendingLockTimeout.value = null
            }
        }
    }

    override suspend fun getRemainingPinCodeAttemptsNumber(): Int {
        return dataStore.data.map { preferences ->
            preferences.getRemainingPinCodeAttemptsNumber()
        }.first()
    }

    override suspend fun onWrongPin() {
        dataStore.edit { preferences ->
            val current = preferences.getRemainingPinCodeAttemptsNumber()
            val remaining = (current - 1).coerceAtLeast(0)
            preferences[remainingAttemptsKey] = remaining
        }
    }

    override suspend fun resetCounter() {
        dataStore.edit { preferences ->
            preferences[remainingAttemptsKey] = lockScreenConfig.maxPinCodeAttemptsBeforeLogout
        }
    }

    override suspend fun getEncryptedCode(): String? {
        return dataStore.data.map { preferences ->
            preferences[pinCodeKey]
        }.first()
    }

    override suspend fun saveEncryptedPinCode(pinCode: String) {
        dataStore.edit { preferences ->
            preferences[pinCodeKey] = pinCode
        }
    }

    override suspend fun deleteEncryptedPinCode() {
        timeoutMutex.withLock {
            dataStore.edit { preferences ->
                preferences.remove(pinCodeKey)
                preferences.remove(lockTimeoutKey)
            }
        }
    }

    override fun isBiometricUnlockAllowed(): Flow<Boolean> {
        return dataStore.data.map { preferences ->
            preferences[biometricUnlockKey] ?: false
        }
    }

    override suspend fun setIsBiometricUnlockAllowed(isAllowed: Boolean) {
        dataStore.edit { preferences ->
            preferences[biometricUnlockKey] = isAllowed
        }
    }

    private fun Preferences.getRemainingPinCodeAttemptsNumber() =
        this[remainingAttemptsKey]?.coerceIn(0, lockScreenConfig.maxPinCodeAttemptsBeforeLogout)
            ?: lockScreenConfig.maxPinCodeAttemptsBeforeLogout
}
