/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.designsystem.components.dialogs

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import io.element.android.compound.theme.ElementTheme
import io.element.android.libraries.designsystem.components.list.TextFieldListItem
import io.element.android.libraries.designsystem.preview.ElementPreview
import io.element.android.libraries.designsystem.preview.PreviewsDayNight
import io.element.android.libraries.designsystem.theme.components.Text
import io.element.android.libraries.ui.strings.CommonStrings

@Composable
fun TextFieldDialog(
    title: String,
    onSubmit: (String) -> Unit,
    onDismissRequest: () -> Unit,
    value: String?,
    placeholder: String?,
    modifier: Modifier = Modifier,
    validation: (String?) -> Boolean = { true },
    onValidationErrorMessage: String? = null,
    autoSelectOnDisplay: Boolean = true,
    minLines: Int = 1,
    maxLines: Int = minLines,
    content: String? = null,
    label: String? = null,
    supportingText: String? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    submitText: String = stringResource(CommonStrings.action_ok),
    destructiveSubmit: Boolean = false,
) {
    val focusRequester = remember { FocusRequester() }
    // rememberTextFieldState places the cursor at the end of the initial text, and survives configuration changes.
    val textFieldState = rememberTextFieldState(initialText = value.orEmpty())
    var canRequestFocus by rememberSaveable { mutableStateOf(false) }
    val canSubmit by remember { derivedStateOf { validation(textFieldState.text.toString()) } }
    val error = if (canSubmit) null else onValidationErrorMessage
    ListDialog(
        title = title,
        onSubmit = { onSubmit(textFieldState.text.toString()) },
        onDismissRequest = onDismissRequest,
        enabled = canSubmit,
        submitText = submitText,
        destructiveSubmit = destructiveSubmit,
        modifier = modifier,
    ) {
        if (content != null) {
            item {
                Text(
                    text = content,
                    style = ElementTheme.typography.fontBodyMdRegular,
                )
            }
        }
        item {
            TextFieldListItem(
                placeholder = placeholder.orEmpty(),
                label = label,
                supportingText = supportingText,
                state = textFieldState,
                error = error,
                keyboardOptions = keyboardOptions,
                onKeyboardAction = {
                    if (canSubmit) {
                        onSubmit(textFieldState.text.toString())
                    }
                },
                minLines = minLines,
                maxLines = maxLines,
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester),
            )
            canRequestFocus = true
        }
    }

    if (autoSelectOnDisplay && canRequestFocus) {
        LaunchedEffect(Unit) {
            focusRequester.requestFocus()
        }
    }
}

@PreviewsDayNight
@Composable
internal fun TextFieldDialogPreview() = ElementPreview {
    TextFieldDialog(
        title = "Title",
        value = "",
        placeholder = "Placeholder",
        onSubmit = {},
        onDismissRequest = {},
    )
}

@PreviewsDayNight
@Composable
internal fun TextFieldDialogWithErrorPreview() = ElementPreview {
    TextFieldDialog(
        title = "Title",
        content = "Some content",
        onSubmit = {},
        validation = { false },
        onDismissRequest = {},
        value = "Value",
        placeholder = "Placeholder",
        label = "Label",
        onValidationErrorMessage = "Error message",
    )
}
