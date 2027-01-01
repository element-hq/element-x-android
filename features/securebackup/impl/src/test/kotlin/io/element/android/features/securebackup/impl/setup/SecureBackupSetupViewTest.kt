/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

@file:OptIn(ExperimentalTestApi::class)

package io.element.android.features.securebackup.impl.setup

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import io.element.android.features.securebackup.impl.R
import io.element.android.features.securebackup.impl.setup.views.A_FORMATTED_RECOVERY_KEY
import io.element.android.libraries.ui.strings.CommonStrings
import io.element.android.tests.testutils.EnsureNeverCalled
import io.element.android.tests.testutils.EventsRecorder
import io.element.android.tests.testutils.clickOn
import io.element.android.tests.testutils.ensureCalledOnce
import io.element.android.tests.testutils.robolectric.RobolectricTest
import org.junit.Test
import org.robolectric.annotation.Config

class SecureBackupSetupViewTest : RobolectricTest() {
    @Test
    @Config(qualifiers = "h1024dp")
    fun `tapping on Save to password manager - emits the expected event`() = runAndroidComposeUiTest {
        val recorder = EventsRecorder<SecureBackupSetupEvent>()
        setSecureBackupSetupView(
            aSecureBackupSetupState(
                setupState = SetupState.Created(A_FORMATTED_RECOVERY_KEY),
                canSaveToPasswordManager = true,
                eventSink = recorder,
            ),
        )
        clickOn(R.string.screen_recovery_key_save_to_password_manager_action)

        recorder.assertSingle(SecureBackupSetupEvent.SaveToPasswordManager)
    }

    @Test
    fun `password manager disabled - hides Save to password manager`() = runAndroidComposeUiTest {
        setSecureBackupSetupView(
            aSecureBackupSetupState(setupState = SetupState.Created(A_FORMATTED_RECOVERY_KEY), canSaveToPasswordManager = false),
        )
        onNodeWithText(activity!!.getString(R.string.screen_recovery_key_save_to_password_manager_action)).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "h1024dp")
    fun `tapping on Done once the key is saved - emits Finish`() = runAndroidComposeUiTest {
        val recorder = EventsRecorder<SecureBackupSetupEvent>()
        setSecureBackupSetupView(
            aSecureBackupSetupState(setupState = SetupState.CreatedAndSaved(A_FORMATTED_RECOVERY_KEY), eventSink = recorder),
        )
        clickOn(CommonStrings.action_done)

        recorder.assertSingle(SecureBackupSetupEvent.Finish)
    }

    @Test
    fun `confirming the dialog - emits Finish`() = runAndroidComposeUiTest {
        val recorder = EventsRecorder<SecureBackupSetupEvent>()
        setSecureBackupSetupView(
            aSecureBackupSetupState(
                setupState = SetupState.Created(A_FORMATTED_RECOVERY_KEY),
                showSaveConfirmationDialog = true,
                eventSink = recorder,
            ),
        )
        clickOn(CommonStrings.action_continue)

        recorder.assertSingle(SecureBackupSetupEvent.Finish)
    }

    @Test
    fun `when finished - calls onSuccess`() = runAndroidComposeUiTest {
        ensureCalledOnce { callback ->
            setSecureBackupSetupView(
                aSecureBackupSetupState(setupState = SetupState.CreatedAndSaved(A_FORMATTED_RECOVERY_KEY), isFinished = true),
                onSuccess = callback,
            )
        }
    }

    private fun AndroidComposeUiTest<ComponentActivity>.setSecureBackupSetupView(
        state: SecureBackupSetupState,
        onSuccess: () -> Unit = EnsureNeverCalled(),
    ) {
        setContent {
            SecureBackupSetupView(
                state = state,
                onSuccess = onSuccess,
                onBackClick = EnsureNeverCalled(),
            )
        }
    }
}
