/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.securebackup.impl.check

sealed interface SecureBackupCheckKeyEvent {
    data class ChangeRecoveryKeyFieldContentsVisibility(val visible: Boolean) : SecureBackupCheckKeyEvent
    data object Submit : SecureBackupCheckKeyEvent
    data object FillFromPasswordManager : SecureBackupCheckKeyEvent
    data object DismissPasswordManagerError : SecureBackupCheckKeyEvent
}
