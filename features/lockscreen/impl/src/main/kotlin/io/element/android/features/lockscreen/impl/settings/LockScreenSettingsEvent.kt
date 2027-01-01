/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.lockscreen.impl.settings

import kotlin.time.Duration

sealed interface LockScreenSettingsEvent {
    data object OnLockTimeout : LockScreenSettingsEvent
    data object OnCustomTimeout : LockScreenSettingsEvent
    data class SetTimeout(val timeout: Duration) : LockScreenSettingsEvent
    data object OnRemovePin : LockScreenSettingsEvent
    data object ConfirmRemovePin : LockScreenSettingsEvent
    data object DismissDialog : LockScreenSettingsEvent
    data object ToggleBiometricAllowed : LockScreenSettingsEvent
}
