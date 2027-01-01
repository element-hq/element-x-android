/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.lockscreen.impl.settings

import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import io.element.android.appconfig.LockScreenConfig.GRACE_PERIOD
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

open class LockScreenSettingsStatePreviewParam : PreviewParameterProvider<LockScreenSettingsState> {
    override val values: Sequence<LockScreenSettingsState>
        get() = sequenceOf(
            aLockScreenSettingsState(),
            aLockScreenSettingsState(isLockMandatory = true),
            aLockScreenSettingsState(dialog = LockScreenSettingsDialog.RemovePin),
            aLockScreenSettingsState(timeout = Duration.ZERO, showToggleBiometric = false),
            aLockScreenSettingsState(timeout = 90.seconds, dialog = LockScreenSettingsDialog.SelectTimeout),
            aLockScreenSettingsState(dialog = LockScreenSettingsDialog.CustomTimeout),
            aLockScreenSettingsState(timeout = 90.seconds, dialog = LockScreenSettingsDialog.CustomTimeout),
            aLockScreenSettingsState(dialog = LockScreenSettingsDialog.TimeoutError),
            aLockScreenSettingsState(timeout = null),
            aLockScreenSettingsState(isSavingTimeout = true),
        )
}

fun aLockScreenSettingsState(
    isLockMandatory: Boolean = false,
    isBiometricEnabled: Boolean = false,
    showToggleBiometric: Boolean = true,
    timeout: Duration? = GRACE_PERIOD,
    dialog: LockScreenSettingsDialog? = null,
    isSavingTimeout: Boolean = false,
) = LockScreenSettingsState(
    timeout = timeout,
    defaultTimeout = GRACE_PERIOD,
    dialog = dialog,
    isSavingTimeout = isSavingTimeout,
    showRemovePinOption = !isLockMandatory,
    isBiometricEnabled = isBiometricEnabled,
    showToggleBiometric = showToggleBiometric,
    eventSink = {}
)
