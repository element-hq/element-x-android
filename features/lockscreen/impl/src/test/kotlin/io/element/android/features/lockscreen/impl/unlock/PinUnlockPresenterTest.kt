/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.lockscreen.impl.unlock

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import com.google.common.truth.Truth.assertThat
import io.element.android.features.lockscreen.impl.biometric.BiometricAuthenticatorManager
import io.element.android.features.lockscreen.impl.biometric.FakeBiometricAuthenticatorManager
import io.element.android.features.lockscreen.impl.fixtures.aPinCodeManager
import io.element.android.features.lockscreen.impl.pin.DefaultPinCodeManagerCallback
import io.element.android.features.lockscreen.impl.pin.PinCodeManager
import io.element.android.features.lockscreen.impl.pin.model.PinEntry
import io.element.android.features.lockscreen.impl.pin.model.assertText
import io.element.android.features.lockscreen.impl.pin.storage.InMemoryLockScreenStore
import io.element.android.features.lockscreen.impl.unlock.keypad.PinKeypadModel
import io.element.android.features.logout.test.FakeLogoutUseCase
import io.element.android.libraries.architecture.AsyncAction
import io.element.android.libraries.architecture.AsyncData
import io.element.android.tests.testutils.consumeItemsUntilPredicate
import io.element.android.tests.testutils.lambda.assert
import io.element.android.tests.testutils.lambda.lambdaRecorder
import io.element.android.tests.testutils.test
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Test

class PinUnlockPresenterTest {
    private val halfCompletePin = "12"
    private val completePin = "1235"

    @Test
    fun `present - success verify flow`() = runTest {
        val presenter = createPinUnlockPresenter()
        presenter.test {
            awaitItem().also { state ->
                assertThat(state.pinEntry).isInstanceOf(AsyncData.Uninitialized::class.java)
                assertThat(state.showWrongPinTitle).isFalse()
                assertThat(state.showSignOutPrompt).isFalse()
                assertThat(state.isUnlocked).isFalse()
                assertThat(state.signOutAction).isInstanceOf(AsyncAction.Uninitialized::class.java)
                assertThat(state.remainingAttempts).isInstanceOf(AsyncData.Uninitialized::class.java)
            }
            awaitItem().also { state ->
                assertThat(state.pinEntry).isInstanceOf(AsyncData.Success::class.java)
                assertThat(state.remainingAttempts).isInstanceOf(AsyncData.Success::class.java)
                state.eventSink(PinUnlockEvent.OnPinKeypadPressed(PinKeypadModel.Number('1')))
                state.eventSink(PinUnlockEvent.OnPinKeypadPressed(PinKeypadModel.Number('2')))
            }
            skipItems(1)
            awaitItem().also { state ->
                state.pinEntry.assertText(halfCompletePin)
                assertThat(state.pinTextFieldState.text.toString()).isEqualTo(halfCompletePin)
                state.eventSink(PinUnlockEvent.OnPinKeypadPressed(PinKeypadModel.Number('3')))
                state.eventSink(PinUnlockEvent.OnPinKeypadPressed(PinKeypadModel.Back))
                state.eventSink(PinUnlockEvent.OnPinKeypadPressed(PinKeypadModel.Empty))
                state.eventSink(PinUnlockEvent.OnPinKeypadPressed(PinKeypadModel.Number('3')))
                state.eventSink(PinUnlockEvent.OnPinKeypadPressed(PinKeypadModel.Number('5')))
            }
            skipItems(4)
            awaitItem().also { state ->
                state.pinEntry.assertText(completePin)
                assertThat(state.isUnlocked).isTrue()
            }
        }
    }

    @Test
    fun `present - failure verify flow`() = runTest {
        val presenter = createPinUnlockPresenter()
        presenter.test {
            skipItems(1)
            val initialState = awaitItem().also { state ->
                assertThat(state.pinEntry).isInstanceOf(AsyncData.Success::class.java)
                assertThat(state.remainingAttempts).isInstanceOf(AsyncData.Success::class.java)
            }
            val numberOfAttempts = initialState.remainingAttempts.dataOrNull() ?: 0
            repeat(numberOfAttempts) {
                // The TextFieldState does not support nested editing: when the PIN is complete and wrong, the presenter clears it.
                // In tests, recomposition is immediate and effects run unconfined, so the clear would happen while the last digit
                // is still being committed. Running the edits in an Unconfined block queues the recomposition until the edits are
                // done, like what happens in production where the recomposition happens on the next frame.
                withContext(Dispatchers.Unconfined) {
                    initialState.eventSink(PinUnlockEvent.OnPinKeypadPressed(PinKeypadModel.Number('1')))
                    initialState.eventSink(PinUnlockEvent.OnPinKeypadPressed(PinKeypadModel.Number('2')))
                    initialState.eventSink(PinUnlockEvent.OnPinKeypadPressed(PinKeypadModel.Number('3')))
                    initialState.eventSink(PinUnlockEvent.OnPinKeypadPressed(PinKeypadModel.Number('4')))
                }
            }
            consumeItemsUntilPredicate { it.remainingAttempts.dataOrNull() == 0 && it.showSignOutPrompt }.last().also { state ->
                state.pinEntry.assertText("")
                assertThat(state.showWrongPinTitle).isTrue()
                assertThat(state.remainingAttempts.dataOrNull()).isEqualTo(0)
                assertThat(state.showSignOutPrompt).isTrue()
                assertThat(state.isSignOutPromptCancellable).isFalse()
            }
        }
    }

    @Test
    fun `present - forgot pin flow`() = runTest {
        val signOutLambda = lambdaRecorder<Boolean, Unit> {}
        val signOut = FakeLogoutUseCase(signOutLambda)
        val presenter = createPinUnlockPresenter(logoutUseCase = signOut)
        presenter.test {
            skipItems(1)
            awaitItem().also { state ->
                assertThat(state.pinEntry).isInstanceOf(AsyncData.Success::class.java)
                assertThat(state.remainingAttempts).isInstanceOf(AsyncData.Success::class.java)
                state.eventSink(PinUnlockEvent.OnForgetPin)
            }
            awaitItem().also { state ->
                assertThat(state.showSignOutPrompt).isTrue()
                assertThat(state.isSignOutPromptCancellable).isTrue()
                state.eventSink(PinUnlockEvent.ClearSignOutPrompt)
            }
            awaitItem().also { state ->
                assertThat(state.showSignOutPrompt).isFalse()
                state.eventSink(PinUnlockEvent.OnForgetPin)
            }
            awaitItem().also { state ->
                assertThat(state.showSignOutPrompt).isTrue()
                state.eventSink(PinUnlockEvent.SignOut)
            }
            skipItems(2)
            awaitItem().also { state ->
                assertThat(state.signOutAction).isInstanceOf(AsyncAction.Success::class.java)
            }
            assert(signOutLambda).isCalledOnce()
        }
    }

    @Test
    fun `present - pin is configured, but deleted in store, sign out prompt will be shown`() = runTest {
        val lockScreenStore = InMemoryLockScreenStore()
        val pinCodeManager = aPinCodeManager(
            lockScreenStore = lockScreenStore,
        )
        val presenter = createPinUnlockPresenter(
            pinCodeManager = pinCodeManager,
        )
        // Delete the pin code from the store
        lockScreenStore.deleteEncryptedPinCode()
        presenter.test {
            skipItems(1)
            awaitItem().also { state ->
                assertThat(state.pinEntry).isInstanceOf(AsyncData.Failure::class.java)
                assertThat(state.showSignOutPrompt).isTrue()
                assertThat(state.isSignOutPromptCancellable).isFalse()
                assertThat(state.remainingAttempts.dataOrNull()).isEqualTo(3)
            }
        }
    }

    @Test
    fun `present - forDeviceUnlock is exposed in state`() = runTest {
        val presenter = createPinUnlockPresenter(forDeviceUnlock = true)
        presenter.test {
            skipItems(1)
            awaitItem().also { state ->
                assertThat(state.canNavigateBack).isTrue()
            }
        }
    }

    @Test
    fun `present - pin text field state changes update pin entry`() = runTest {
        val presenter = createPinUnlockPresenter()
        presenter.test {
            skipItems(1)
            awaitItem().also { state ->
                state.pinTextFieldState.setTextAndPlaceCursorAtEnd(halfCompletePin)
            }
            awaitItem().also { state ->
                state.pinEntry.assertText(halfCompletePin)
            }
        }
    }

    private fun AsyncData<PinEntry>.assertText(text: String) {
        assertThat(dataOrNull()).isNotNull()
        dataOrNull()?.assertText(text)
    }

    private suspend fun TestScope.createPinUnlockPresenter(
        forDeviceUnlock: Boolean = false,
        biometricAuthenticatorManager: BiometricAuthenticatorManager = FakeBiometricAuthenticatorManager(),
        callback: PinCodeManager.Callback = DefaultPinCodeManagerCallback(),
        logoutUseCase: FakeLogoutUseCase = FakeLogoutUseCase(logoutLambda = {}),
        pinCodeManager: PinCodeManager = aPinCodeManager()
    ): PinUnlockPresenter {
        pinCodeManager.apply {
            addCallback(callback)
            createPinCode(completePin)
        }
        return PinUnlockPresenter(
            forDeviceUnlock = forDeviceUnlock,
            pinCodeManager = pinCodeManager,
            biometricAuthenticatorManager = biometricAuthenticatorManager,
            logoutUseCase = logoutUseCase,
            coroutineScope = this,
            pinUnlockHelper = PinUnlockHelper(biometricAuthenticatorManager, pinCodeManager),
        )
    }
}
