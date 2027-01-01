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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewParameter
import io.element.android.features.lockscreen.impl.R
import io.element.android.libraries.designsystem.components.dialogs.ConfirmationDialog
import io.element.android.libraries.designsystem.components.dialogs.ErrorDialog
import io.element.android.libraries.designsystem.components.dialogs.ListOption
import io.element.android.libraries.designsystem.components.dialogs.SingleSelectionDialog
import io.element.android.libraries.designsystem.components.preferences.PreferenceCategory
import io.element.android.libraries.designsystem.components.preferences.PreferenceDivider
import io.element.android.libraries.designsystem.components.preferences.PreferencePage
import io.element.android.libraries.designsystem.components.preferences.PreferenceSwitch
import io.element.android.libraries.designsystem.preview.ElementPreview
import io.element.android.libraries.designsystem.preview.PreviewsDayNight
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
            }
            SingleSelectionDialog(
                title = stringResource(R.string.screen_app_lock_settings_timeout_title),
                options = options.toImmutableList(),
                initialSelection = selected,
                onSelectOption = { index -> save(presets[index]) },
                onDismissRequest = ::dismiss,
            )
        }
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
