/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.lockscreen.impl.settings

import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.insert
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.selectAll
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.unit.dp
import io.element.android.compound.theme.ElementTheme
import io.element.android.features.lockscreen.impl.R
import io.element.android.libraries.designsystem.components.dialogs.ConfirmationDialog
import io.element.android.libraries.designsystem.components.dialogs.ErrorDialog
import io.element.android.libraries.designsystem.components.dialogs.ListDialog
import io.element.android.libraries.designsystem.components.dialogs.ListOption
import io.element.android.libraries.designsystem.components.dialogs.SingleSelectionDialog
import io.element.android.libraries.designsystem.components.form.DigitsOnlyInputTransformation
import io.element.android.libraries.designsystem.components.preferences.PreferenceCategory
import io.element.android.libraries.designsystem.components.preferences.PreferenceDivider
import io.element.android.libraries.designsystem.components.preferences.PreferencePage
import io.element.android.libraries.designsystem.components.preferences.PreferenceSwitch
import io.element.android.libraries.designsystem.preview.ElementPreview
import io.element.android.libraries.designsystem.preview.PreviewsDayNight
import io.element.android.libraries.designsystem.theme.components.FilledTextField
import io.element.android.libraries.designsystem.theme.components.ListItem
import io.element.android.libraries.designsystem.theme.components.ListItemStyle
import io.element.android.libraries.designsystem.theme.components.Text
import io.element.android.libraries.ui.strings.CommonStrings
import kotlinx.collections.immutable.toImmutableList
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@Composable
fun LockScreenSettingsView(
    state: LockScreenSettingsState,
    onChangePinClick: () -> Unit,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    PreferencePage(
        title = stringResource(CommonStrings.common_screen_lock),
        onBackClick = onBackClick,
        modifier = modifier
    ) {
        PreferenceCategory(showTopDivider = false) {
            ListItem(
                content = {
                    Text(stringResource(id = R.string.screen_app_lock_settings_change_pin))
                },
                onClick = onChangePinClick,
            )
            PreferenceDivider()
            ListItem(
                content = { Text(stringResource(R.string.screen_app_lock_settings_timeout_title)) },
                supportingContent = { Text(timeoutSummary(state)) },
                enabled = state.timeout != null && !state.isSavingTimeout,
                onClick = { state.eventSink(LockScreenSettingsEvent.OnLockTimeout) },
            )
            if (state.showRemovePinOption) {
                PreferenceDivider()
                ListItem(
                    content = {
                        Text(stringResource(id = R.string.screen_app_lock_settings_remove_pin))
                    },
                    style = ListItemStyle.Destructive,
                    onClick = {
                        state.eventSink(LockScreenSettingsEvent.OnRemovePin)
                    }
                )
            }
            if (state.showToggleBiometric) {
                PreferenceDivider()
                PreferenceSwitch(
                    title = stringResource(id = R.string.screen_app_lock_settings_enable_biometric_unlock),
                    isChecked = state.isBiometricEnabled,
                    onCheckedChange = {
                        state.eventSink(LockScreenSettingsEvent.ToggleBiometricAllowed)
                    }
                )
            }
        }
    }
    LockScreenSettingsDialogs(state)
}

@Composable
private fun timeoutSummary(state: LockScreenSettingsState): String = when {
    state.isSavingTimeout -> stringResource(CommonStrings.common_saving)
    state.timeout == null -> stringResource(CommonStrings.common_loading)
    else -> stringResource(R.string.screen_app_lock_settings_timeout_summary, formatTimeout(state.timeout))
}

@Composable
private fun LockScreenSettingsDialogs(state: LockScreenSettingsState) {
    val dialog = state.dialog ?: return
    fun dismiss() = state.eventSink(LockScreenSettingsEvent.DismissDialog)
    fun save(timeout: Duration) = state.eventSink(LockScreenSettingsEvent.SetTimeout(timeout))

    val presets = remember(state.defaultTimeout) {
        sortedSetOf(Duration.ZERO, 30.seconds, 1.minutes, state.defaultTimeout).toList()
    }
    val selected = presets.indexOf(state.timeout).takeIf { it >= 0 }
    val customTimeout = state.timeout.takeIf { selected == null }
    when (dialog) {
        LockScreenSettingsDialog.RemovePin -> ConfirmationDialog(
            title = stringResource(R.string.screen_app_lock_settings_remove_pin_alert_title),
            content = stringResource(R.string.screen_app_lock_settings_remove_pin_alert_message),
            onSubmitClick = { state.eventSink(LockScreenSettingsEvent.ConfirmRemovePin) },
            onDismiss = ::dismiss,
        )
        LockScreenSettingsDialog.SelectTimeout -> {
            val defaultLabel = stringResource(R.string.screen_app_lock_settings_timeout_default)
            val options = presets.map { duration ->
                ListOption(formatTimeout(duration), defaultLabel.takeIf { duration == state.defaultTimeout })
            } + ListOption(stringResource(R.string.screen_app_lock_settings_timeout_custom), customTimeout?.let { formatTimeout(it) })
            SingleSelectionDialog(
                title = stringResource(R.string.screen_app_lock_settings_timeout_title),
                options = options.toImmutableList(),
                initialSelection = selected ?: presets.size,
                onSelectOption = { presets.getOrNull(it)?.let(::save) ?: state.eventSink(LockScreenSettingsEvent.OnCustomTimeout) },
                onDismissRequest = ::dismiss,
            )
        }
        LockScreenSettingsDialog.CustomTimeout -> CustomTimeoutDialog(customTimeout, ::save, ::dismiss)
        LockScreenSettingsDialog.TimeoutError -> ErrorDialog(
            content = stringResource(R.string.error_lock_timeout_save),
            onSubmit = ::dismiss,
        )
    }
}

@Composable
private fun formatTimeout(timeout: Duration): String {
    if (timeout == Duration.ZERO) return stringResource(R.string.screen_app_lock_settings_timeout_immediate)
    val locale = LocalConfiguration.current.locales[0]
    val formatter = remember(locale) { MeasureFormat.getInstance(locale, MeasureFormat.FormatWidth.WIDE) }
    return remember(timeout, formatter) {
        timeout.toComponents { days, hours, minutes, seconds, _ ->
            val parts = buildList {
                if (days != 0L) add(Measure(days, MeasureUnit.DAY))
                if (hours != 0) add(Measure(hours, MeasureUnit.HOUR))
                if (minutes != 0) add(Measure(minutes, MeasureUnit.MINUTE))
                if (seconds != 0) add(Measure(seconds, MeasureUnit.SECOND))
            }
            formatter.formatMeasures(*parts.toTypedArray())
        }
    }
}

@Composable
private fun CustomTimeoutDialog(initial: Duration?, onSave: (Duration) -> Unit, onDismiss: () -> Unit) {
    fun TextFieldState.number() = text.toString().ifEmpty { "0" }.toLongOrNull()

    val minutes = rememberTextFieldState(initial?.inWholeMinutes?.toString().orEmpty())
    val seconds = rememberTextFieldState(initial?.let { (it.inWholeSeconds % 60).toString() }.orEmpty())
    val minutePart = minutes.number()?.minutes?.takeIf(Duration::isFinite)
    val secondPart = seconds.number()?.takeIf { it in 0..59 }?.seconds
    val timeout = if (minutePart != null && secondPart != null) minutePart + secondPart else null

    ListDialog(
        title = stringResource(R.string.screen_app_lock_settings_timeout_title),
        submitText = stringResource(CommonStrings.action_save),
        enabled = timeout?.isFinite() == true && (minutes.text.isNotEmpty() || seconds.text.isNotEmpty()),
        onSubmit = { timeout?.let(onSave) },
        onDismissRequest = onDismiss,
    ) {
        item {
            val focusRequester = remember { FocusRequester() }
            Row(modifier = Modifier.focusRequester(focusRequester), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TimeoutField(minutes, stringResource(R.string.screen_app_lock_settings_minutes), ImeAction.Next, isError = minutePart == null)
                Text(":", modifier = Modifier.alignByBaseline(), style = ElementTheme.typography.fontHeadingXlRegular)
                TimeoutField(seconds, stringResource(R.string.screen_app_lock_settings_seconds), ImeAction.Done, isError = secondPart == null)
            }
            LaunchedEffect(Unit) { focusRequester.requestFocus() }
        }
    }
}

@Composable
private fun RowScope.TimeoutField(state: TextFieldState, label: String, imeAction: ImeAction, isError: Boolean) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    LaunchedEffect(focused) { if (focused) state.edit { selectAll() } }
    val colors = ElementTheme.colors
    val shape = RoundedCornerShape(12.dp)
    val accent = if (isError) colors.textCriticalPrimary else colors.textActionAccent
    Column(modifier = Modifier.weight(1f).alignByBaseline(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FilledTextField(
            state = state,
            modifier = Modifier.semantics { contentDescription = label }.border(2.dp, if (focused || isError) accent else Color.Transparent, shape),
            textStyle = ElementTheme.typography.fontHeadingXlRegular.copy(textAlign = TextAlign.Center),
            isError = isError,
            inputTransformation = DigitsOnlyInputTransformation,
            outputTransformation = { if (length < 2) insert(0, "0".repeat(2 - length)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = imeAction),
            lineLimits = TextFieldLineLimits.SingleLine,
            interactionSource = interactionSource,
            shape = shape,
            colors = TextFieldDefaults.colors(
                focusedContainerColor = colors.bgAccentSubtle,
                unfocusedContainerColor = colors.bgSubtleSecondary,
                errorContainerColor = colors.bgCriticalSubtle,
                focusedTextColor = accent,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
        )
        Text(label, style = ElementTheme.typography.fontBodyMdMedium, color = if (focused || isError) accent else colors.textSecondary)
    }
}

@PreviewsDayNight
@Composable
internal fun LockScreenSettingsViewPreview(
    @PreviewParameter(LockScreenSettingsStatePreviewParam::class) state: LockScreenSettingsState,
) {
    ElementPreview {
        LockScreenSettingsView(
            state = state,
            onChangePinClick = {},
            onBackClick = {},
        )
    }
}
