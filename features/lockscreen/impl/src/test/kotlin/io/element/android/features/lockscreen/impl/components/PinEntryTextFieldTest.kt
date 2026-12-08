/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

@file:OptIn(ExperimentalTestApi::class)

package io.element.android.features.lockscreen.impl.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import com.google.common.truth.Truth.assertThat
import io.element.android.libraries.ui.strings.CommonStrings
import io.element.android.tests.testutils.robolectric.RobolectricTest
import org.junit.Test

class PinEntryTextFieldTest : RobolectricTest() {
    @Test
    fun `typing keeps only digits and caps the length to the pin size`() = runAndroidComposeUiTest<ComponentActivity> {
        val state = TextFieldState()
        setContent {
            PinEntryTextField(
                state = state,
                pinSize = 4,
                isSecured = true,
            )
        }
        val label = activity!!.getString(CommonStrings.a11y_pin_field)
        onNodeWithContentDescription(label, substring = true).performClick()
        onAllNodes(isRoot()).onFirst().performKeyInput {
            listOf(Key.One, Key.A, Key.Two, Key.Minus, Key.Three, Key.Four, Key.Five, Key.Six).forEach { pressKey(it) }
        }
        runOnIdle {
            assertThat(state.text.toString()).isEqualTo("1234")
        }
    }
}
