/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import androidx.compose.ui.unit.dp
import io.element.android.libraries.designsystem.components.avatar.AvatarData
import io.element.android.libraries.designsystem.components.avatar.AvatarSize
import io.element.android.libraries.designsystem.components.avatar.AvatarType
import io.element.android.libraries.testtags.TestTags
import io.element.android.tests.testutils.robolectric.RobolectricTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
class AvatarPickerViewTest : RobolectricTest() {
    @Test
    fun `empty avatar picker is exposed as a button`() = runAndroidComposeUiTest<ComponentActivity> {
        var clickCount = 0
        setContent {
            AvatarPickerView(
                state = AvatarPickerState.Pick(buttonSize = 56.dp),
                onClick = { clickCount++ },
            )
        }

        onNodeWithTag(TestTags.editAvatar.value)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .performClick()
        runOnIdle { assertEquals(1, clickCount) }
    }

    @Test
    fun `selected avatar picker exposes one button to accessibility`() = runAndroidComposeUiTest<ComponentActivity> {
        var clickCount = 0
        setContent {
            AvatarPickerView(
                state = AvatarPickerState.Selected(
                    avatarData = AvatarData(
                        id = "@user:example.com",
                        name = "User",
                        size = AvatarSize.EditRoomDetails,
                    ),
                    type = AvatarType.User,
                ),
                onClick = { clickCount++ },
            )
        }

        onNodeWithTag(TestTags.editAvatar.value)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .performClick()
        onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)).assertCountEquals(1)
        runOnIdle { assertEquals(1, clickCount) }
    }
}
