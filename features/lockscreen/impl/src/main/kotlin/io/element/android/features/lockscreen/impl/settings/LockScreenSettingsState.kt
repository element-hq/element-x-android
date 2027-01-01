/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.lockscreen.impl.settings

import kotlin.time.Duration

enum class LockScreenSettingsDialog {
    RemovePin,
    SelectTimeout,
    CustomTimeout,
    TimeoutError,
}

data class LockScreenSettingsState(
    val timeout: Duration?,
    val defaultTimeout: Duration,
    val dialog: LockScreenSettingsDialog?,
    val isSavingTimeout: Boolean,
    val showRemovePinOption: Boolean,
    val isBiometricEnabled: Boolean,
    val showToggleBiometric: Boolean,
    val eventSink: (LockScreenSettingsEvent) -> Unit
)
