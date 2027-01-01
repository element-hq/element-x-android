/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2024, 2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

@file:OptIn(ExperimentalTestApi::class)

package io.element.android.features.securebackup.impl.enter

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import com.google.common.truth.Truth.assertThat
import io.element.android.features.securebackup.impl.R
import io.element.android.features.securebackup.impl.passwordmanager.PasswordManagerError
import io.element.android.features.securebackup.impl.setup.views.A_FORMATTED_RECOVERY_KEY
import io.element.android.libraries.architecture.AsyncAction
import io.element.android.libraries.testtags.TestTags
import io.element.android.libraries.ui.strings.CommonStrings
import io.element.android.tests.testutils.EnsureNeverCalled
import io.element.android.tests.testutils.EventsRecorder
import io.element.android.tests.testutils.clickOn
import io.element.android.tests.testutils.ensureCalledOnce
import io.element.android.tests.testutils.pressBack
import io.element.android.tests.testutils.pressBackKey
import io.element.android.tests.testutils.robolectric.RobolectricTest
import org.junit.Test
import org.robolectric.annotation.Config

class SecureBackupEnterRecoveryKeyViewTest : RobolectricTest() {
    @Test
    fun `back key pressed - calls onBackClick`() = runAndroidComposeUiTest {
        ensureCalledOnce { callback ->
            setSecureBackupEnterRecoveryKeyView(
                aSecureBackupEnterRecoveryKeyState(),
                onBackClick = callback,
            )
            pressBackKey()
        }
    }

    @Test
    fun `back button clicked - calls onBackClick`() = runAndroidComposeUiTest {
        ensureCalledOnce { callback ->
            setSecureBackupEnterRecoveryKeyView(
                aSecureBackupEnterRecoveryKeyState(),
                onBackClick = callback,
            )
            pressBack()
        }
    }

    @Test
    @Config(qualifiers = "h1024dp")
    fun `tapping on Continue when key is valid - calls expected action`() = runAndroidComposeUiTest {
        val recorder = EventsRecorder<SecureBackupEnterRecoveryKeyEvent>()
        setSecureBackupEnterRecoveryKeyView(
            aSecureBackupEnterRecoveryKeyState(isSubmitEnabled = true, eventSink = recorder),
        )
        clickOn(CommonStrings.action_continue)

        recorder.assertSingle(SecureBackupEnterRecoveryKeyEvent.Submit)
    }

    @Test
    @Config(qualifiers = "h1024dp")
    fun `tapping on Fill from password manager - emits the expected event`() = runAndroidComposeUiTest {
        val recorder = EventsRecorder<SecureBackupEnterRecoveryKeyEvent>()
        setSecureBackupEnterRecoveryKeyView(
            aSecureBackupEnterRecoveryKeyState(recoveryKey = "", canFillFromPasswordManager = true, eventSink = recorder),
        )
        clickOn(R.string.screen_recovery_key_fill_from_password_manager_action)

        recorder.assertSingle(SecureBackupEnterRecoveryKeyEvent.FillFromPasswordManager)
    }

    @Test
    fun `password manager disabled - hides Fill from password manager`() = runAndroidComposeUiTest {
        setSecureBackupEnterRecoveryKeyView(aSecureBackupEnterRecoveryKeyState(canFillFromPasswordManager = false))
        onNodeWithText(activity!!.getString(R.string.screen_recovery_key_fill_from_password_manager_action)).assertDoesNotExist()
    }

    @Test
    fun `dismissing the password manager error - emits the expected event`() = runAndroidComposeUiTest {
        val recorder = EventsRecorder<SecureBackupEnterRecoveryKeyEvent>()
        setSecureBackupEnterRecoveryKeyView(
            aSecureBackupEnterRecoveryKeyState(passwordManagerError = PasswordManagerError.CredentialForAnotherAccount, eventSink = recorder),
        )
        clickOn(CommonStrings.action_ok)

        recorder.assertSingle(SecureBackupEnterRecoveryKeyEvent.ClearDialog)
    }

    @Test
    fun `entering a char updates the recovery key`() = runAndroidComposeUiTest {
        val recorder = EventsRecorder<SecureBackupEnterRecoveryKeyEvent>(expectEvents = false)
        val keyValue = A_FORMATTED_RECOVERY_KEY
        val state = aSecureBackupEnterRecoveryKeyState(isSubmitEnabled = true, eventSink = recorder)
        setSecureBackupEnterRecoveryKeyView(state)
        onNodeWithTag(TestTags.recoveryKey.value).performTextInput("X")
        assertThat(state.recoveryKey.text.toString()).isEqualTo("${keyValue}X")
    }

    @Test
    @Config(qualifiers = "h1024dp")
    fun `toggling the visibility of the textfield changes it`() = runAndroidComposeUiTest {
        val recorder = EventsRecorder<SecureBackupEnterRecoveryKeyEvent>()
        val keyValue = A_FORMATTED_RECOVERY_KEY
        setSecureBackupEnterRecoveryKeyView(aSecureBackupEnterRecoveryKeyState(isSubmitEnabled = true, eventSink = recorder))

        // Initially, the text field should be visible
        onNodeWithText(keyValue).assertExists()

        onNodeWithContentDescription(activity!!.getString(CommonStrings.a11y_hide_password)).performClick()

        waitForIdle()

        recorder.assertSingle(SecureBackupEnterRecoveryKeyEvent.ChangeRecoveryKeyFieldContentsVisibility(false))
    }

    @Test
    fun `validating from keyboard emits the expected event`() = runAndroidComposeUiTest {
        val recorder = EventsRecorder<SecureBackupEnterRecoveryKeyEvent>()
        setSecureBackupEnterRecoveryKeyView(
            aSecureBackupEnterRecoveryKeyState(isSubmitEnabled = true, eventSink = recorder),
        )
        onNodeWithTag(TestTags.recoveryKey.value).performImeAction()
        recorder.assertSingle(SecureBackupEnterRecoveryKeyEvent.Submit)
    }

    @Test
    fun `when submit action succeeds - calls onDone`() = runAndroidComposeUiTest {
        ensureCalledOnce { callback ->
            setSecureBackupEnterRecoveryKeyView(
                aSecureBackupEnterRecoveryKeyState(submitAction = AsyncAction.Success(Unit)),
                onDone = callback,
            )
        }
    }

    private fun AndroidComposeUiTest<ComponentActivity>.setSecureBackupEnterRecoveryKeyView(
        state: SecureBackupEnterRecoveryKeyState,
        onDone: () -> Unit = EnsureNeverCalled(),
        onBackClick: () -> Unit = EnsureNeverCalled(),
    ) {
        setContent {
            SecureBackupEnterRecoveryKeyView(
                state = state,
                onSuccess = onDone,
                onBackClick = onBackClick,
            )
        }
    }
}
