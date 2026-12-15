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
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import io.element.android.compound.tokens.generated.CompoundIcons
import io.element.android.libraries.designsystem.components.list.ListItemContent
import io.element.android.tests.testutils.robolectric.RobolectricTest
import org.junit.Assert.assertEquals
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

    @Test
    fun `clickable list item with a leading checkbox and a trailing icon is exposed as a checkbox`() = runAndroidComposeUiTest<ComponentActivity> {
        setContent {
            ListItem(
                leadingContent = ListItemContent.Checkbox(checked = true),
                trailingContent = ListItemContent.Icon(IconSource.Vector(CompoundIcons.ChevronRight())),
                onClick = {},
                content = { Text(TITLE) },
            )
        }
        onNodeWithText(TITLE).assert(hasRole(Role.Checkbox))
    }

    @Test
    fun `clickable list item with a leading radio button and a trailing icon is exposed as a radio button`() = runAndroidComposeUiTest<ComponentActivity> {
        setContent {
            ListItem(
                leadingContent = ListItemContent.RadioButton(selected = true),
                trailingContent = ListItemContent.Icon(IconSource.Vector(CompoundIcons.ChevronRight())),
                onClick = {},
                content = { Text(TITLE) },
            )
        }
        onNodeWithText(TITLE).assert(hasRole(Role.RadioButton))
    }

    @Test
    fun `clicking a list item invokes the callback once`() {
        listOf(
            null,
            ListItemContent.Text("Trailing"),
            ListItemContent.Switch(checked = true),
            ListItemContent.Checkbox(checked = true),
            ListItemContent.RadioButton(selected = true),
        ).forEach { trailingContent ->
            runAndroidComposeUiTest<ComponentActivity> {
                var clickCount = 0
                setContent {
                    ListItem(
                        trailingContent = trailingContent,
                        onClick = { clickCount++ },
                        content = { Text(TITLE) },
                    )
                }
                onNodeWithText(TITLE).performClick()
                runOnIdle { assertEquals("Click count for $trailingContent", 1, clickCount) }
            }
        }
    }

    @Test
    fun `clicking a list item with a disabled control does not invoke the callback`() = runAndroidComposeUiTest<ComponentActivity> {
        var clickCount = 0
        setContent {
            ListItem(
                trailingContent = ListItemContent.Checkbox(checked = false, enabled = false),
                onClick = { clickCount++ },
                content = { Text(TITLE) },
            )
        }
        onNodeWithText(TITLE).performClick()
        runOnIdle { assertEquals(0, clickCount) }
    }

    @Test
    fun `clicking an always clickable list item with a disabled control invokes the callback`() = runAndroidComposeUiTest<ComponentActivity> {
        var clickCount = 0
        setContent {
            ListItem(
                trailingContent = ListItemContent.Checkbox(checked = false, enabled = false),
                enabled = false,
                alwaysClickable = true,
                onClick = { clickCount++ },
                content = { Text(TITLE) },
            )
        }
        onNodeWithText(TITLE).performClick()
        runOnIdle { assertEquals(1, clickCount) }
    }

    @Test
    fun `non clickable list item with a switch exposes its state without a click action`() = runAndroidComposeUiTest<ComponentActivity> {
        setContent {
            ListItem(
                trailingContent = ListItemContent.Switch(checked = true),
                content = { Text(TITLE) },
            )
        }
        onNodeWithText(TITLE)
            .assert(hasRole(Role.Switch))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.On))
            .assert(hasNoClickAction())
            .assertIsEnabled()
    }

    @Test
    fun `non clickable list item with a radio button exposes its state without a click action`() = runAndroidComposeUiTest<ComponentActivity> {
        setContent {
            ListItem(
                trailingContent = ListItemContent.RadioButton(selected = true),
                content = { Text(TITLE) },
            )
        }
        onNodeWithText(TITLE)
            .assert(hasRole(Role.RadioButton))
            .assertIsSelected()
            .assert(hasNoClickAction())
    }

    @Test
    fun `non clickable list item with a disabled checkbox is exposed as disabled`() = runAndroidComposeUiTest<ComponentActivity> {
        setContent {
            ListItem(
                trailingContent = ListItemContent.Checkbox(checked = false, enabled = false),
                content = { Text(TITLE) },
            )
        }
        onNodeWithText(TITLE)
            .assert(hasRole(Role.Checkbox))
            .assert(hasNoClickAction())
            .assertIsNotEnabled()
    }

    private fun hasNoClickAction() = SemanticsMatcher.keyNotDefined(SemanticsActions.OnClick)

    private fun hasRole(role: Role) = SemanticsMatcher.expectValue(SemanticsProperties.Role, role)

    private companion object {
        const val TITLE = "Title"
    }
}
