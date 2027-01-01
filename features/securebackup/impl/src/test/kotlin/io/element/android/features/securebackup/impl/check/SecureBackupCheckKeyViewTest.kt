/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

@file:OptIn(ExperimentalTestApi::class)

package io.element.android.features.securebackup.impl.check

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import com.google.common.truth.Truth.assertThat
import io.element.android.features.securebackup.impl.R
import io.element.android.features.securebackup.impl.passwordmanager.PasswordManagerError
import io.element.android.libraries.testtags.TestTags
import io.element.android.libraries.ui.strings.CommonStrings
import io.element.android.tests.testutils.EnsureNeverCalled
import io.element.android.tests.testutils.EventsRecorder
import io.element.android.tests.testutils.assertNoNodeWithText
import io.element.android.tests.testutils.clickOn
import io.element.android.tests.testutils.ensureCalledOnce
import io.element.android.tests.testutils.pressBackKey
import io.element.android.tests.testutils.robolectric.RobolectricTest
import org.junit.Test
import org.robolectric.annotation.Config

class SecureBackupCheckKeyViewTest : RobolectricTest() {
    @Test
    fun `back key pressed - calls onBackClick`() = runAndroidComposeUiTest {
        ensureCalledOnce { callback ->
            setSecureBackupCheckKeyView(aSecureBackupCheckKeyState(), onBackClick = callback)
            pressBackKey()
        }
    }

    @Test
    @Config(qualifiers = "h1024dp")
    fun `tapping on Continue when a key is entered - submits it`() = runAndroidComposeUiTest {
        val recorder = EventsRecorder<SecureBackupCheckKeyEvent>()
        setSecureBackupCheckKeyView(aSecureBackupCheckKeyState(recoveryKey = "aRecoveryKey", isSubmitEnabled = true, eventSink = recorder))
        clickOn(CommonStrings.action_continue)
        recorder.assertSingle(SecureBackupCheckKeyEvent.Submit)
    }

    @Test
    fun `entering a char updates the recovery key`() = runAndroidComposeUiTest {
        val recorder = EventsRecorder<SecureBackupCheckKeyEvent>(expectEvents = false)
        val state = aSecureBackupCheckKeyState(recoveryKey = "aRecoveryKey", isSubmitEnabled = true, eventSink = recorder)
        setSecureBackupCheckKeyView(state)
        onNodeWithTag(TestTags.recoveryKey.value).performTextInput("X")
        assertThat(state.recoveryKey.text.toString()).isEqualTo("aRecoveryKeyX")
    }

    @Test
    fun `entering a recovery key with spaces in the empty field removes the spaces`() = runAndroidComposeUiTest {
        val state = aSecureBackupCheckKeyState(eventSink = EventsRecorder(expectEvents = false))
        setSecureBackupCheckKeyView(state)
        onNodeWithTag(TestTags.recoveryKey.value).performTextInput(A_FORMATTED_RECOVERY_KEY)
        assertThat(state.recoveryKey.text.toString()).isEqualTo(A_FORMATTED_RECOVERY_KEY.replace(" ", ""))
    }

    @Test
    fun `validating from the keyboard submits the key`() = runAndroidComposeUiTest {
        val recorder = EventsRecorder<SecureBackupCheckKeyEvent>()
        setSecureBackupCheckKeyView(aSecureBackupCheckKeyState(recoveryKey = "aRecoveryKey", isSubmitEnabled = true, eventSink = recorder))
        onNodeWithTag(TestTags.recoveryKey.value).performImeAction()
        recorder.assertSingle(SecureBackupCheckKeyEvent.Submit)
    }

    @Test
    fun `an incorrect key - is reported`() = runAndroidComposeUiTest {
        setSecureBackupCheckKeyView(aSecureBackupCheckKeyState(recoveryKey = "1234", isKeyIncorrect = true))
        onNodeWithText(activity!!.getString(R.string.screen_recovery_key_confirm_error_title)).assertExists()
    }

    @Test
    fun `a key not checked yet - is not reported as incorrect`() = runAndroidComposeUiTest {
        setSecureBackupCheckKeyView(aSecureBackupCheckKeyState(recoveryKey = "1234", isSubmitEnabled = true))
        assertNoNodeWithText(R.string.screen_recovery_key_confirm_error_title)
    }

    @Test
    fun `once the key is confirmed - the done button finishes and going back is not possible`() = runAndroidComposeUiTest {
        ensureCalledOnce { callback ->
            setSecureBackupCheckKeyView(aSecureBackupCheckKeyState(isCompleted = true), onDone = callback)
            pressBackKey()
            clickOn(CommonStrings.action_done)
        }
    }

    @Test
    @Config(qualifiers = "h1024dp")
    fun `tapping on Fill from password manager - emits the expected event`() = runAndroidComposeUiTest {
        val recorder = EventsRecorder<SecureBackupCheckKeyEvent>()
        setSecureBackupCheckKeyView(aSecureBackupCheckKeyState(canFillFromPasswordManager = true, eventSink = recorder))
        clickOn(R.string.screen_recovery_key_fill_from_password_manager_action)
        recorder.assertSingle(SecureBackupCheckKeyEvent.FillFromPasswordManager)
    }

    @Test
    fun `password manager disabled - hides Fill from password manager`() = runAndroidComposeUiTest {
        setSecureBackupCheckKeyView(aSecureBackupCheckKeyState(canFillFromPasswordManager = false))
        assertNoNodeWithText(R.string.screen_recovery_key_fill_from_password_manager_action)
    }

    @Test
    fun `dismissing the password manager error - emits the expected event`() = runAndroidComposeUiTest {
        val recorder = EventsRecorder<SecureBackupCheckKeyEvent>()
        setSecureBackupCheckKeyView(aSecureBackupCheckKeyState(passwordManagerError = PasswordManagerError.NotFound, eventSink = recorder))
        clickOn(CommonStrings.action_ok)
        recorder.assertSingle(SecureBackupCheckKeyEvent.DismissPasswordManagerError)
    }

    private companion object {
        const val A_FORMATTED_RECOVERY_KEY = "EsTM njec uHYA yHmh dQdW Nj4o bNRU 9jMN XGMc KUNM UFr5 R8GY"
    }

    private fun AndroidComposeUiTest<ComponentActivity>.setSecureBackupCheckKeyView(
        state: SecureBackupCheckKeyState,
        onDone: () -> Unit = EnsureNeverCalled(),
        onBackClick: () -> Unit = EnsureNeverCalled(),
    ) {
        setContent {
            SecureBackupCheckKeyView(
                state = state,
                doneButtonText = CommonStrings.action_done,
                onDone = onDone,
                onBackClick = onBackClick,
            )
        }
    }
}
