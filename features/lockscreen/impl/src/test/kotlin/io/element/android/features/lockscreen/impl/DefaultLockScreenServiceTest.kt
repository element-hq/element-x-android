/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.lockscreen.impl

import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import io.element.android.features.lockscreen.impl.biometric.FakeBiometricAuthenticatorManager
import io.element.android.features.lockscreen.impl.fixtures.aLockScreenConfig
import io.element.android.features.lockscreen.impl.pin.PinCodeManager
import io.element.android.features.lockscreen.impl.pin.createDefaultPinCodeManager
import io.element.android.features.lockscreen.impl.pin.storage.InMemoryLockScreenStore
import io.element.android.features.lockscreen.impl.storage.LockScreenStore
import io.element.android.features.lockscreen.impl.storage.PreferencesLockScreenStore
import io.element.android.libraries.preferences.api.store.PreferenceDataStoreFactory
import io.element.android.libraries.preferences.test.FakePreferenceDataStoreFactory
import io.element.android.libraries.sessionstorage.api.observer.SessionObserver
import io.element.android.libraries.sessionstorage.test.observer.FakeSessionObserver
import io.element.android.services.appnavstate.api.AppForegroundStateService
import io.element.android.services.appnavstate.test.FakeAppForegroundStateService
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.time.Duration.Companion.seconds

class DefaultLockScreenServiceTest {
    @Test
    fun `when the pin is not mandatory and no pin is configured isSetupRequired emits false`() = runTest {
        val sut = createDefaultLockScreenService(
            lockScreenConfig = aLockScreenConfig(isPinMandatory = false)
        )
        sut.isSetupRequired().test {
            assertThat(awaitItem()).isFalse()
        }
    }

    @Test
    fun `when the pin is mandatory, isSetupRequired emits true`() = runTest {
        val store = InMemoryLockScreenStore()
        val pinCodeManager = createDefaultPinCodeManager(store)
        val sut = createDefaultLockScreenService(
            lockScreenConfig = aLockScreenConfig(isPinMandatory = true),
            lockScreenStore = store,
            pinCodeManager = pinCodeManager,
        )
        sut.isSetupRequired().test {
            assertThat(awaitItem()).isTrue()
            pinCodeManager.createPinCode("1234")
            assertThat(awaitItem()).isFalse()
            pinCodeManager.deletePinCode()
            assertThat(awaitItem()).isTrue()
        }
    }

    @Test
    fun `when the last session is deleted, the pin code is removed and the timeout is reset`() = runTest {
        val sessionObserver = FakeSessionObserver()
        val config = aLockScreenConfig(isPinMandatory = true)
        val dataStore = FakePreferenceDataStoreFactory().create("test")
        val factory = object : PreferenceDataStoreFactory {
            override fun create(name: String) = dataStore
        }
        fun createStore() = PreferencesLockScreenStore(factory, config, backgroundScope)

        val store = createStore()
        val pinCodeManager = createDefaultPinCodeManager(store)
        val sut = createDefaultLockScreenService(
            lockScreenConfig = config,
            lockScreenStore = store,
            pinCodeManager = pinCodeManager,
            sessionObserver = sessionObserver,
        )
        sut.isPinSetup().test {
            assertThat(awaitItem()).isFalse()
            pinCodeManager.createPinCode("1234")
            assertThat(awaitItem()).isTrue()
            assertThat(store.lockTimeout.filterNotNull().first()).isEqualTo(config.gracePeriod)
            store.setLockTimeout(90.seconds)

            sessionObserver.onSessionDeleted("userId", wasLastSession = false)
            expectNoEvents()
            assertThat(createStore().lockTimeout.filterNotNull().first()).isEqualTo(90.seconds)

            sessionObserver.onSessionDeleted("userId", wasLastSession = true)
            assertThat(awaitItem()).isFalse()
            assertThat(createStore().lockTimeout.filterNotNull().first()).isEqualTo(config.gracePeriod)
        }
    }
}

private fun TestScope.createDefaultLockScreenService(
    lockScreenConfig: LockScreenConfig = aLockScreenConfig(),
    lockScreenStore: LockScreenStore = InMemoryLockScreenStore(),
    pinCodeManager: PinCodeManager = createDefaultPinCodeManager(lockScreenStore),
    sessionObserver: SessionObserver = FakeSessionObserver(),
    appForegroundStateService: AppForegroundStateService = FakeAppForegroundStateService(),
) = DefaultLockScreenService(
    lockScreenConfig = lockScreenConfig,
    lockScreenStore = lockScreenStore,
    pinCodeManager = pinCodeManager,
    coroutineScope = backgroundScope,
    sessionObserver = sessionObserver,
    appForegroundStateService = appForegroundStateService,
    biometricAuthenticatorManager = FakeBiometricAuthenticatorManager(),
)
