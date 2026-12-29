/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.login.impl.screens.loginpassword

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import io.element.android.features.login.impl.accountprovider.AccountProviderDataSource
import io.element.android.features.login.impl.accountprovider.SaveAccountProviderToHistory
import io.element.android.libraries.architecture.AsyncData
import io.element.android.libraries.architecture.Presenter
import io.element.android.libraries.matrix.api.auth.MatrixAuthenticationService
import io.element.android.libraries.matrix.api.core.SessionId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@AssistedInject
class LoginPasswordPresenter(
    @Assisted
    private val initialLogin: String,
    private val authenticationService: MatrixAuthenticationService,
    private val accountProviderDataSource: AccountProviderDataSource,
    private val saveAccountProviderToHistory: SaveAccountProviderToHistory,
) : Presenter<LoginPasswordState> {
    @AssistedFactory
    interface Factory {
        fun create(initialLogin: String): LoginPasswordPresenter
    }

    @Composable
    override fun present(): LoginPasswordState {
        val localCoroutineScope = rememberCoroutineScope()
        val loginAction: MutableState<AsyncData<SessionId>> = remember {
            mutableStateOf(AsyncData.Uninitialized)
        }

        val login = rememberTextFieldState(initialLogin)
        // Note: not using rememberTextFieldState() to avoid saving the password in the saved instance state
        val password = remember { TextFieldState() }
        val accountProvider by accountProviderDataSource.flow.collectAsState()

        fun handleEvent(event: LoginPasswordEvent) {
            when (event) {
                LoginPasswordEvent.Submit -> {
                    localCoroutineScope.submit(login, password, loginAction)
                }
                LoginPasswordEvent.ClearError -> loginAction.value = AsyncData.Uninitialized
            }
        }

        return LoginPasswordState(
            accountProvider = accountProvider,
            login = login,
            password = password,
            loginAction = loginAction.value,
            eventSink = ::handleEvent,
        )
    }

    private fun CoroutineScope.submit(
        login: TextFieldState,
        password: TextFieldState,
        loggedInState: MutableState<AsyncData<SessionId>>,
    ) = launch {
        loggedInState.value = AsyncData.Loading()
        authenticationService.login(login.text.toString().trim(), password.text.toString())
            .onSuccess { sessionId ->
                saveAccountProviderToHistory()
                loggedInState.value = AsyncData.Success(sessionId)
            }
            .onFailure { failure ->
                loggedInState.value = AsyncData.Failure(failure)
            }
    }
}
