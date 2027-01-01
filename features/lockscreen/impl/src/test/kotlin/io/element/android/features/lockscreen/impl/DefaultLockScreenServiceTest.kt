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
import io.element.android.features.lockscreen.api.LockScreenLockState
import io.element.android.features.lockscreen.impl.biometric.FakeBiometricAuthenticatorManager
import io.element.android.features.lockscreen.impl.fixtures.aLockScreenConfig
import io.element.android.features.lockscreen.impl.pin.PinCodeManager
import io.element.android.features.lockscreen.impl.pin.createDefaultPinCodeManager
import io.element.android.features.lockscreen.impl.pin.storage.InMemoryLockScreenStore
import io.element.android.features.lockscreen.impl.settings.LockScreenSettingsEvent
import io.element.android.features.lockscreen.impl.settings.LockScreenSettingsPresenter
import io.element.android.features.lockscreen.impl.storage.LockScreenStore
import io.element.android.features.lockscreen.impl.storage.PreferencesLockScreenStore
import io.element.android.libraries.preferences.api.store.PreferenceDataStoreFactory
import io.element.android.libraries.preferences.test.FakePreferenceDataStoreFactory
import io.element.android.libraries.sessionstorage.api.observer.SessionObserver
import io.element.android.libraries.sessionstorage.test.observer.FakeSessionObserver
import io.element.android.tests.testutils.consumeItemsUntilPredicate
import io.element.android.tests.testutils.test
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

class DefaultLockScreenServiceTest {
    @Test
    fun `when the app locks again, only the latest request can unlock it`() = runTest {
        val sut = createUnlockedService(Duration.ZERO)
        sut.onAppHidden(0)
        val previous = sut.lockState.value as LockScreenLockState.Locked
        sut.onAppVisible(0)
        assertThat(sut.lockState.value).isSameInstanceAs(previous)

        sut.onAppHidden(1)
        sut.cancelPendingLeave()
        sut.onAppVisible(2)
        val current = sut.lockState.value as LockScreenLockState.Locked
        sut.unlock(previous)
        assertThat(sut.lockState.value).isSameInstanceAs(current)
        sut.unlock(current)
        assertThat(sut.lockState.value).isEqualTo(LockScreenLockState.Unlocked)
    }

    @Test
    fun `when the app is obscured, it only locks if the user leaves`() = runTest {
        val sut = createUnlockedService(Duration.ZERO)
        sut.onAppObscured(0)
        assertThat(sut.lockState.value).isEqualTo(LockScreenLockState.Obscured)
        sut.cancelPendingLeave()
        assertThat(sut.lockState.value).isEqualTo(LockScreenLockState.Unlocked)

        sut.onAppObscured(2)
        sut.onAppVisible(2)
        assertThat(sut.lockState.value).isInstanceOf(LockScreenLockState.Locked::class.java)
    }

    @Test
    fun `when the grace period has elapsed, the app locks on return`() = runTest {
        val sut = createUnlockedService(30.seconds)
        for (start in listOf(0L, 30_000L)) {
            sut.onAppHidden(start)
            sut.onAppVisible(start + 29_999)
            assertThat(sut.lockState.value).isEqualTo(LockScreenLockState.Unlocked)
        }

        sut.onAppObscured(60_000)
        sut.onAppHidden(61_000)
        sut.cancelPendingLeave()
        sut.onAppVisible(90_000)
        assertThat(sut.lockState.value).isInstanceOf(LockScreenLockState.Locked::class.java)
    }

    @Test
    fun `when the timeout is set to zero, the app locks even before the setting is saved`() = runTest {
        val config = aLockScreenConfig()
        val store = PreferencesLockScreenStore(FakePreferenceDataStoreFactory(), config, backgroundScope)
        val pinCodeManager = createDefaultPinCodeManager(store)
        val sut = createUnlockedService(30.seconds, store, pinCodeManager)
        val presenter = LockScreenSettingsPresenter(config, pinCodeManager, store, FakeBiometricAuthenticatorManager(), backgroundScope)

        presenter.test {
            awaitItem().eventSink(LockScreenSettingsEvent.SetTimeout(Duration.ZERO))
            sut.onAppHidden(0)
            assertThat(sut.lockState.value).isInstanceOf(LockScreenLockState.Locked::class.java)
            consumeItemsUntilPredicate { it.timeout == Duration.ZERO && !it.isSavingTimeout }
        }
    }

    @Test
    fun `when the pin is not mandatory and no pin is configured, the app stays unlocked`() = runTest {
        val sut = createDefaultLockScreenService()
        assertThat(sut.isSetupRequired().first()).isFalse()
        sut.onAppObscured(0)
        assertThat(sut.lockState.value).isEqualTo(LockScreenLockState.Unlocked)
        sut.onAppHidden(0)
        sut.onAppVisible(300_000)
        assertThat(sut.lockState.value).isEqualTo(LockScreenLockState.Unlocked)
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

private suspend fun TestScope.createUnlockedService(
    timeout: Duration,
    store: LockScreenStore = InMemoryLockScreenStore(),
    pinCodeManager: PinCodeManager = createDefaultPinCodeManager(store),
): DefaultLockScreenService {
    pinCodeManager.createPinCode("1235")
    store.setLockTimeout(timeout)
    val service = createDefaultLockScreenService(lockScreenStore = store, pinCodeManager = pinCodeManager)
    service.unlock(service.lockState.filterIsInstance<LockScreenLockState.Locked>().first())
    return service
}

private fun TestScope.createDefaultLockScreenService(
    lockScreenConfig: LockScreenConfig = aLockScreenConfig(),
    lockScreenStore: LockScreenStore = InMemoryLockScreenStore(),
    pinCodeManager: PinCodeManager = createDefaultPinCodeManager(lockScreenStore),
    sessionObserver: SessionObserver = FakeSessionObserver(),
) = DefaultLockScreenService(
    lockScreenConfig = lockScreenConfig,
    lockScreenStore = lockScreenStore,
    pinCodeManager = pinCodeManager,
    coroutineScope = backgroundScope,
    sessionObserver = sessionObserver,
    biometricAuthenticatorManager = FakeBiometricAuthenticatorManager(),
)
