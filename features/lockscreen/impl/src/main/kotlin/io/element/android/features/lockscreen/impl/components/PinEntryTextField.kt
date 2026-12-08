/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.lockscreen.impl.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldDecorator
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.maxLengthTrim
import androidx.compose.foundation.text.input.then
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.element.android.compound.theme.ElementTheme
import io.element.android.features.lockscreen.impl.pin.model.PinDigit
import io.element.android.features.lockscreen.impl.pin.model.PinEntry
import io.element.android.libraries.designsystem.components.form.DigitsOnlyInputTransformation
import io.element.android.libraries.designsystem.preview.ElementPreview
import io.element.android.libraries.designsystem.preview.PreviewsDayNight
import io.element.android.libraries.designsystem.theme.pinDigitBg
import io.element.android.libraries.ui.strings.CommonPlurals
import io.element.android.libraries.ui.strings.CommonStrings

@Composable
fun PinEntryTextField(
    state: TextFieldState,
    pinSize: Int,
    isSecured: Boolean,
    modifier: Modifier = Modifier,
    initialIsFocus: Boolean = false,
) {
    var isFocused by remember { mutableStateOf(initialIsFocus) }
    val pinEntry = PinEntry.createEmpty(pinSize).fillWith(state.text.toString())
    val inputTransformation = remember(pinSize) {
        DigitsOnlyInputTransformation.then(InputTransformation.maxLengthTrim(pinSize))
    }
    val filledCount = pinEntry.digits.count { it is PinDigit.Filled }
    val pinFieldLabel = stringResource(CommonStrings.a11y_pin_field)
    val digitsEnteredLabel = pluralStringResource(CommonPlurals.a11y_digits_entered, filledCount, filledCount)
    BasicTextField(
        modifier = modifier
            .onFocusChanged { isFocused = it.isFocused }
            .clearAndSetSemantics {
                contentDescription = "$pinFieldLabel, $digitsEnteredLabel"
            },
        state = state,
        inputTransformation = inputTransformation,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
        decorator = TextFieldDecorator {
            PinEntryRow(pinEntry = pinEntry, isSecured = isSecured, isFocused = isFocused)
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PinEntryRow(
    pinEntry: PinEntry,
    isSecured: Boolean,
    isFocused: Boolean,
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp, alignment = Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val focusedIndex = pinEntry.digits.indexOfFirst { it is PinDigit.Empty }
        pinEntry.digits.forEachIndexed { index, digit ->
            PinDigitView(
                digit = digit,
                isSecured = isSecured,
                isFocused = isFocused && index == focusedIndex
            )
        }
    }
}

@Composable
private fun PinDigitView(
    digit: PinDigit,
    isSecured: Boolean,
    isFocused: Boolean,
) {
    val shape = RoundedCornerShape(8.dp)
    val appearanceModifier = when (digit) {
        PinDigit.Empty -> {
            if (isFocused) {
                Modifier.border(2.dp, ElementTheme.colors.borderFocused, shape)
            } else {
                Modifier.border(1.dp, ElementTheme.colors.iconPrimary, shape)
            }
        }
        is PinDigit.Filled -> {
            Modifier.background(ElementTheme.colors.pinDigitBg, shape)
        }
    }
    Box(
        modifier = Modifier
            .size(48.dp)
            .then(appearanceModifier),
        contentAlignment = Alignment.Center,
    ) {
        if (digit is PinDigit.Filled) {
            val text = if (isSecured) {
                "•"
            } else {
                digit.value.toString()
            }
            Text(
                text = text,
                style = ElementTheme.typography.fontHeadingMdBold
            )
        }
    }
}

@PreviewsDayNight
@Composable
internal fun PinEntryTextFieldPreview() {
    ElementPreview {
        Column(
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            listOf(true, false).forEach { isSecured ->
                listOf(true, false).forEach { initialIsFocus ->
                    PinEntryTextField(
                        state = remember { TextFieldState("12") },
                        pinSize = 4,
                        isSecured = isSecured,
                        initialIsFocus = initialIsFocus,
                    )
                }
            }
        }
    }
}
