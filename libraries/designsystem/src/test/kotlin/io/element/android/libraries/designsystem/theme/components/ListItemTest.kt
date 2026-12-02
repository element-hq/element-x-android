/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

@file:OptIn(ExperimentalTestApi::class)

package io.element.android.libraries.designsystem.theme.components

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import io.element.android.compound.tokens.generated.CompoundIcons
import io.element.android.libraries.designsystem.components.list.ListItemContent
import io.element.android.tests.testutils.robolectric.RobolectricTest
import org.junit.Test

class ListItemTest : RobolectricTest() {
    @Test
    fun `clickable list item is exposed as a button`() = runAndroidComposeUiTest<ComponentActivity> {
        setContent {
            ListItem(
                leadingContent = ListItemContent.Icon(IconSource.Vector(CompoundIcons.TakePhoto())),
                onClick = {},
                content = { Text(TITLE) },
            )
        }
        onNodeWithText(TITLE).assert(hasRole(Role.Button))
    }

    @Test
    fun `non clickable list item has no role`() = runAndroidComposeUiTest<ComponentActivity> {
        setContent {
            ListItem(
                content = { Text(TITLE) },
            )
        }
        onNodeWithText(TITLE).assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Role))
    }

    @Test
    fun `clickable list item with a switch is exposed as a switch`() = runAndroidComposeUiTest<ComponentActivity> {
        setContent {
            ListItem(
                trailingContent = ListItemContent.Switch(checked = true),
                onClick = {},
                content = { Text(TITLE) },
            )
        }
        onNodeWithText(TITLE).assert(hasRole(Role.Switch))
    }

    @Test
    fun `clickable list item with a checkbox is exposed as a checkbox`() = runAndroidComposeUiTest<ComponentActivity> {
        setContent {
            ListItem(
                trailingContent = ListItemContent.Checkbox(checked = true),
                onClick = {},
                content = { Text(TITLE) },
            )
        }
        onNodeWithText(TITLE).assert(hasRole(Role.Checkbox))
    }

    @Test
    fun `clickable list item with a radio button is exposed as a radio button`() = runAndroidComposeUiTest<ComponentActivity> {
        setContent {
            ListItem(
                leadingContent = ListItemContent.RadioButton(selected = true),
                onClick = {},
                content = { Text(TITLE) },
            )
        }
        onNodeWithText(TITLE).assert(hasRole(Role.RadioButton))
    }

    private fun hasRole(role: Role) = SemanticsMatcher.expectValue(SemanticsProperties.Role, role)

    private companion object {
        const val TITLE = "Title"
    }
}
