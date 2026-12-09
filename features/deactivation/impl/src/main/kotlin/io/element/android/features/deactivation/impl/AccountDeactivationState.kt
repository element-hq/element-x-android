/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2024, 2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.deactivation.impl

import androidx.compose.foundation.text.input.TextFieldState
import io.element.android.libraries.architecture.AsyncAction

data class AccountDeactivationState(
    val deactivateFormState: DeactivateFormState,
    val accountDeactivationAction: AsyncAction<Unit>,
    val eventSink: (AccountDeactivationEvent) -> Unit,
) {
    val submitEnabled: Boolean
        get() = accountDeactivationAction is AsyncAction.Uninitialized &&
            deactivateFormState.password.text.isNotEmpty()
}

data class DeactivateFormState(
    val eraseData: Boolean,
    val password: TextFieldState,
)
