/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.login.api

import io.element.android.libraries.matrix.api.core.SessionId

/**
 * What to do when a login link is opened.
 */
sealed interface LoginLinkAction {
    /**
     * There is no session yet, start the login flow.
     */
    data object Login : LoginLinkAction

    /**
     * The login hint matches an existing session, which must become the current one.
     */
    data class SwitchToSession(val sessionId: SessionId) : LoginLinkAction

    /**
     * The login link cannot be used, the user has to be informed.
     * @param error the reason why the login link cannot be used.
     * @param latestSessionId the latest session, if any, to display the error on top of.
     */
    data class ShowError(
        val error: LoginLinkError,
        val latestSessionId: SessionId?,
    ) : LoginLinkAction

    /**
     * Start the login flow to add an account, on top of the latest session.
     */
    data class AddAccount(val latestSessionId: SessionId) : LoginLinkAction
}
