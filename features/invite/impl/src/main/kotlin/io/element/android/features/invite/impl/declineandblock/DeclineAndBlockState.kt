/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.invite.impl.declineandblock

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Immutable
import io.element.android.libraries.architecture.AsyncAction

@Immutable
data class DeclineAndBlockState(
    val reportRoom: Boolean,
    val reportReason: TextFieldState,
    val blockUser: Boolean,
    val declineAction: AsyncAction<Unit>,
    val canDecline: Boolean,
    val eventSink: (DeclineAndBlockEvent) -> Unit
)
