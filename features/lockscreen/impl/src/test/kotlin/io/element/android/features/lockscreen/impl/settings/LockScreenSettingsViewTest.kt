/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

@file:OptIn(ExperimentalTestApi::class)

package io.element.android.features.lockscreen.impl.settings

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import io.element.android.features.lockscreen.impl.R
import io.element.android.libraries.ui.strings.CommonStrings
import io.element.android.tests.testutils.EventsRecorder
import io.element.android.tests.testutils.robolectric.RobolectricTest
import org.junit.Test
import kotlin.time.Duration.Companion.seconds

class LockScreenSettingsViewTest : RobolectricTest() {
    @Test
    fun `entering a custom timeout requires valid seconds`() = runAndroidComposeUiTest<ComponentActivity> {
        val events = EventsRecorder<LockScreenSettingsEvent>()
        val state = aLockScreenSettingsState(dialog = LockScreenSettingsDialog.CustomTimeout).copy(eventSink = events)
        setContent {
            LockScreenSettingsView(state, onChangePinClick = {}, onBackClick = {})
        }

        val context = checkNotNull(activity)
        val minutes = onNodeWithContentDescription(context.getString(R.string.screen_app_lock_settings_minutes))
        val seconds = onNodeWithContentDescription(context.getString(R.string.screen_app_lock_settings_seconds))
        val save = onNodeWithText(context.getString(CommonStrings.action_save))
        save.assertIsNotEnabled()
        minutes.assertIsFocused().performTextInput("1")
        minutes.performImeAction()
        seconds.assertIsFocused().performTextInput("60")
        save.assertIsNotEnabled()
        minutes.performClick()
        seconds.performClick().performTextInput("30")
        save.performClick()
        events.assertSingle(LockScreenSettingsEvent.SetTimeout(90.seconds))
    }
}
