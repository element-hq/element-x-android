/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.securebackup.impl.setup.views

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.unit.dp
import io.element.android.compound.theme.ElementTheme
import io.element.android.compound.tokens.generated.CompoundIcons
import io.element.android.features.securebackup.impl.R
import io.element.android.features.securebackup.impl.tools.RecoveryKeyOutputTransformation
import io.element.android.libraries.designsystem.modifiers.clickableIfNotNull
import io.element.android.libraries.designsystem.preview.ElementPreview
import io.element.android.libraries.designsystem.preview.PreviewsDayNight
import io.element.android.libraries.designsystem.theme.components.CircularProgressIndicator
import io.element.android.libraries.designsystem.theme.components.Icon
import io.element.android.libraries.designsystem.theme.components.PasswordVisibilityToggle
import io.element.android.libraries.designsystem.theme.components.SecureTextField
import io.element.android.libraries.designsystem.theme.components.Text
import io.element.android.libraries.designsystem.theme.components.TextField
import io.element.android.libraries.designsystem.theme.components.TextFieldValidity
import io.element.android.libraries.testtags.TestTags
import io.element.android.libraries.testtags.testTag
import io.element.android.libraries.ui.strings.CommonStrings

@Composable
internal fun RecoveryKeyView(
    state: RecoveryKeyViewState,
    onClick: (() -> Unit)?,
    recoveryKey: TextFieldState?,
    onSubmit: (() -> Unit)?,
    toggleRecoveryKeyVisibility: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    recoveryKeyInputTransformation: InputTransformation? = null,
    label: String = stringResource(id = CommonStrings.common_recovery_key),
    footerText: String? = null,
    errorText: String? = null,
    hideFooter: Boolean = false,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = label,
            style = ElementTheme.typography.fontBodyMdRegular,
            color = if (errorText != null) ElementTheme.colors.textCriticalPrimary else ElementTheme.colors.textPrimary,
        )
        RecoveryKeyContent(
            state = state,
            onClick = onClick,
            recoveryKey = recoveryKey,
            recoveryKeyInputTransformation = recoveryKeyInputTransformation,
            onSubmit = onSubmit,
            toggleRecoveryKeyVisibility = toggleRecoveryKeyVisibility,
            isInvalid = errorText != null,
        )
        when {
            errorText != null -> Text(
                text = errorText,
                color = ElementTheme.colors.textCriticalPrimary,
                style = ElementTheme.typography.fontBodySmRegular,
            )
            footerText != null -> Text(
                text = footerText,
                color = ElementTheme.colors.textSecondary,
                style = ElementTheme.typography.fontBodySmRegular,
            )
            !hideFooter -> RecoveryKeyFooter(state)
        }
    }
}

@Composable
private fun RecoveryKeyContent(
    state: RecoveryKeyViewState,
    onClick: (() -> Unit)?,
    recoveryKey: TextFieldState?,
    recoveryKeyInputTransformation: InputTransformation?,
    onSubmit: (() -> Unit)?,
    toggleRecoveryKeyVisibility: (Boolean) -> Unit,
    isInvalid: Boolean,
) {
    when (state.recoveryKeyUserStory) {
        RecoveryKeyUserStory.Setup,
        RecoveryKeyUserStory.Change -> RecoveryKeyStaticContent(state, onClick)
        RecoveryKeyUserStory.Enter -> RecoveryKeyFormContent(
            state = state,
            toggleRecoveryKeyVisibility = toggleRecoveryKeyVisibility,
            recoveryKey = recoveryKey,
            recoveryKeyInputTransformation = recoveryKeyInputTransformation,
            onSubmit = onSubmit,
            isInvalid = isInvalid,
        )
    }
}

@Composable
private fun RecoveryKeyStaticContent(
    state: RecoveryKeyViewState,
    onClick: (() -> Unit)?,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(
                color = ElementTheme.colors.bgSubtleSecondary,
            )
            .clickableIfNotNull(onClick)
            .padding(horizontal = 16.dp, vertical = 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (state.formattedRecoveryKey != null) {
            RecoveryKeyWithCopy(
                recoveryKey = state.formattedRecoveryKey,
                alpha = 1f,
            )
        } else {
            // Use an invisible recovery key to ensure that the Box size is correct.
            val fakeFormattedRecoveryKey = List(12) { "XXXX" }.joinToString(" ")
            RecoveryKeyWithCopy(
                recoveryKey = fakeFormattedRecoveryKey,
                alpha = 0f,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (state.inProgress) {
                    CircularProgressIndicator(
                        modifier = Modifier
                            .progressSemantics()
                            .padding(end = 8.dp)
                            .size(16.dp),
                        color = ElementTheme.colors.textPrimary,
                        strokeWidth = 1.5.dp,
                    )
                }
                Text(
                    text = stringResource(
                        id = when {
                            state.inProgress -> R.string.screen_recovery_key_generating_key
                            state.recoveryKeyUserStory == RecoveryKeyUserStory.Change -> R.string.screen_recovery_key_change_generate_key
                            else -> R.string.screen_recovery_key_setup_generate_key
                        }
                    ),
                    textAlign = TextAlign.Center,
                    style = ElementTheme.typography.fontBodyLgMedium,
                )
            }
        }
    }
}

@Composable
private fun RecoveryKeyWithCopy(
    recoveryKey: String,
    alpha: Float,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(alpha),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = recoveryKey,
            color = ElementTheme.colors.textSecondary,
            style = ElementTheme.typography.fontBodyLgRegular.copy(fontFamily = FontFamily.Monospace),
            modifier = Modifier.weight(1f),
        )
        Icon(
            imageVector = CompoundIcons.Copy(),
            contentDescription = stringResource(id = CommonStrings.action_copy),
            tint = ElementTheme.colors.iconSecondary,
        )
    }
}

@Composable
private fun RecoveryKeyFormContent(
    state: RecoveryKeyViewState,
    toggleRecoveryKeyVisibility: (Boolean) -> Unit,
    recoveryKey: TextFieldState?,
    recoveryKeyInputTransformation: InputTransformation?,
    onSubmit: (() -> Unit)?,
    isInvalid: Boolean,
) {
    recoveryKey ?: error("recoveryKey should not be null")
    onSubmit ?: error("onSubmit should not be null")
    if (state.inProgress) {
        // Ensure recovery key is hidden when user submits the form
        toggleRecoveryKeyVisibility(false)
    }
    // A different text field is used when the visibility is toggled, so restore the focus if the field had it.
    val focusRequester = remember { FocusRequester() }
    var isFocused by remember { mutableStateOf(false) }
    var restoreFocus by remember { mutableStateOf(false) }
    LaunchedEffect(state.displayTextFieldContents) {
        if (restoreFocus) {
            restoreFocus = false
            focusRequester.requestFocus()
        }
    }
    val modifier = Modifier
        .fillMaxWidth()
        .focusRequester(focusRequester)
        .onFocusChanged { isFocused = it.isFocused }
        .testTag(TestTags.recoveryKey)
        .semantics {
            contentType = ContentType.Password
        }
    val enabled = state.inProgress.not()
    val validity = if (isInvalid) TextFieldValidity.Invalid else TextFieldValidity.None
    val keyboardOptions = KeyboardOptions(
        keyboardType = KeyboardType.Password,
        imeAction = ImeAction.Done,
    )
    val onKeyboardAction = KeyboardActionHandler { onSubmit() }
    val placeholder = stringResource(id = R.string.screen_recovery_key_confirm_key_placeholder)
    val trailingIcon: @Composable () -> Unit = {
        PasswordVisibilityToggle(
            visible = state.displayTextFieldContents,
            onToggle = {
                restoreFocus = isFocused
                toggleRecoveryKeyVisibility(!state.displayTextFieldContents)
            },
        )
    }
    if (state.displayTextFieldContents) {
        // Do not format the text if it contains spaces, to let user enter a passphrase
        val keyHasSpace by remember(recoveryKey) { derivedStateOf { recoveryKey.text.contains(' ') } }
        TextField(
            state = recoveryKey,
            modifier = modifier,
            lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 2),
            enabled = enabled,
            validity = validity,
            inputTransformation = recoveryKeyInputTransformation,
            outputTransformation = if (keyHasSpace) null else RecoveryKeyOutputTransformation,
            keyboardOptions = keyboardOptions,
            onKeyboardAction = onKeyboardAction,
            placeholder = placeholder,
            trailingIcon = trailingIcon,
        )
    } else {
        // Note: a secure text field is always single line.
        SecureTextField(
            state = recoveryKey,
            modifier = modifier,
            enabled = enabled,
            validity = validity,
            inputTransformation = recoveryKeyInputTransformation,
            textObfuscationMode = TextObfuscationMode.Hidden,
            keyboardOptions = keyboardOptions,
            onKeyboardAction = onKeyboardAction,
            placeholder = placeholder,
            trailingIcon = trailingIcon,
        )
    }
}

@Composable
private fun RecoveryKeyFooter(state: RecoveryKeyViewState) {
    when (state.recoveryKeyUserStory) {
        RecoveryKeyUserStory.Setup,
        RecoveryKeyUserStory.Change -> {
            if (state.formattedRecoveryKey == null) {
                Text(
                    text = stringResource(
                        id = if (state.recoveryKeyUserStory == RecoveryKeyUserStory.Change) {
                            R.string.screen_recovery_key_change_generate_key_description
                        } else {
                            R.string.screen_recovery_key_setup_generate_key_description
                        }
                    ),
                    color = ElementTheme.colors.textSecondary,
                    style = ElementTheme.typography.fontBodySmRegular,
                )
            } else {
                Text(
                    text = stringResource(id = R.string.screen_recovery_key_save_key_description),
                    color = ElementTheme.colors.textSecondary,
                    style = ElementTheme.typography.fontBodySmRegular,
                )
            }
        }
        RecoveryKeyUserStory.Enter -> {
            Text(
                text = stringResource(id = R.string.screen_recovery_key_confirm_key_description),
                color = ElementTheme.colors.textSecondary,
                style = ElementTheme.typography.fontBodySmRegular,
            )
        }
    }
}

@PreviewsDayNight
@Composable
internal fun RecoveryKeyViewPreview(
    @PreviewParameter(RecoveryKeyViewStatePreviewParam::class) state: RecoveryKeyViewState
) = ElementPreview {
    RecoveryKeyView(
        state = state,
        onClick = {},
        recoveryKey = remember { TextFieldState(state.formattedRecoveryKey.orEmpty()) },
        onSubmit = {},
        toggleRecoveryKeyVisibility = {},
    )
}
