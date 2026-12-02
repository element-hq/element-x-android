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
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import io.element.android.libraries.matrix.ui.media.AvatarAction
import io.element.android.tests.testutils.robolectric.RobolectricTest
import kotlinx.collections.immutable.persistentListOf
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
class AvatarActionBottomSheetTest : RobolectricTest() {
    private val actions = persistentListOf(AvatarAction.TakePhoto, AvatarAction.ChoosePhoto, AvatarAction.Remove)

    @Test
    fun `avatar actions are exposed as buttons`() = runAndroidComposeUiTest<ComponentActivity> {
        setContent {
            AvatarActionBottomSheet(
                actions = actions,
                isVisible = true,
                onSelectAction = {},
                onDismiss = {},
            )
        }

        actions.forEach { action ->
            onNodeWithText(activity!!.getString(action.titleResId))
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        }
    }

    @Test
    fun `clicking an avatar action invokes the callback`() = runAndroidComposeUiTest<ComponentActivity> {
        var selectedAction: AvatarAction? = null
        setContent {
            AvatarActionBottomSheet(
                actions = actions,
                isVisible = true,
                onSelectAction = { selectedAction = it },
                onDismiss = {},
            )
        }

        onNodeWithText(activity!!.getString(AvatarAction.TakePhoto.titleResId)).performClick()

        runOnIdle { assertEquals(AvatarAction.TakePhoto, selectedAction) }
    }
}
