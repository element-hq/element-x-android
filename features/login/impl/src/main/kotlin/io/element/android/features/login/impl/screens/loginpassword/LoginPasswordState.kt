/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.login.impl.screens.loginpassword

import androidx.compose.foundation.text.input.TextFieldState
import io.element.android.libraries.architecture.AsyncData
import io.element.android.libraries.matrix.api.accountprovider.AccountProvider
import io.element.android.libraries.matrix.api.core.SessionId

data class LoginPasswordState(
    val accountProvider: AccountProvider,
    val login: TextFieldState,
    val password: TextFieldState,
    val loginAction: AsyncData<SessionId>,
    val eventSink: (LoginPasswordEvent) -> Unit
) {
    val submitEnabled: Boolean
        get() = loginAction !is AsyncData.Failure &&
            login.text.isNotEmpty() &&
            password.text.isNotEmpty()
}
