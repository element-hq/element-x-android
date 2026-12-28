/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.designsystem.theme.components

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldDecorator
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.element.android.compound.theme.ElementTheme
import io.element.android.libraries.architecture.coverage.ExcludeFromCoverage
import io.element.android.libraries.designsystem.preview.ElementPreviewDark
import io.element.android.libraries.designsystem.preview.ElementPreviewLight
import io.element.android.libraries.designsystem.preview.PreviewGroup
import io.element.android.libraries.designsystem.utils.allBooleans

/**
 * A single line text field which obfuscates its content, to be used for passwords and other secrets.
 * Use [textObfuscationMode] to reveal the content, for instance when the user toggles the password visibility.
 */
@Composable
fun SecureTextField(
    state: TextFieldState,
    modifier: Modifier = Modifier,
    label: String? = null,
    supportingText: String? = null,
    placeholder: String? = null,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    validity: TextFieldValidity = TextFieldValidity.None,
    enabled: Boolean = true,
    textObfuscationMode: TextObfuscationMode = TextObfuscationMode.Hidden,
    inputTransformation: InputTransformation? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
    onKeyboardAction: KeyboardActionHandler? = null,
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
) {
    val isFocused by interactionSource.collectIsFocusedAsState()
    BasicSecureTextField(
        state = state,
        modifier = modifier,
        textStyle = textFieldStyle(enabled),
        interactionSource = interactionSource,
        enabled = enabled,
        inputTransformation = inputTransformation,
        textObfuscationMode = textObfuscationMode,
        cursorBrush = SolidColor(ElementTheme.colors.textPrimary),
        keyboardOptions = keyboardOptions,
        onKeyboardAction = onKeyboardAction,
        decorator = TextFieldDecorator { innerTextField ->
            DecorationBox(
                label = label,
                readOnly = false,
                enabled = enabled,
                isFocused = isFocused,
                validity = validity,
                leadingIcon = leadingIcon,
                placeholder = placeholder,
                isTextEmpty = state.text.isEmpty(),
                innerTextField = innerTextField,
                trailingIcon = trailingIcon,
                supportingText = supportingText,
            )
        }
    )
}

@Preview(group = PreviewGroup.TextFields)
@Composable
internal fun SecureTextFieldsLightPreview() = ElementPreviewLight { SecureContentToPreview() }

@Preview(group = PreviewGroup.TextFields)
@Composable
internal fun SecureTextFieldsDarkPreview() = ElementPreviewDark { SecureContentToPreview() }

@Composable
@ExcludeFromCoverage
private fun SecureContentToPreview() {
    Column(modifier = Modifier.padding(4.dp)) {
        listOf(TextObfuscationMode.Hidden, TextObfuscationMode.Visible).forEach { mode ->
            allBooleans.forEach { enabled ->
                SecureTextField(
                    state = rememberTextFieldState("Secret"),
                    label = "Password",
                    textObfuscationMode = mode,
                    enabled = enabled,
                )
                Spacer(modifier = Modifier.height(2.dp))
            }
        }
    }
}
