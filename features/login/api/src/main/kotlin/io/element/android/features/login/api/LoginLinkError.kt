/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.login.api

import android.os.Parcelable
import kotlinx.parcelize.Parcelize

/**
 * The reason why a login link cannot be used.
 */
sealed interface LoginLinkError : Parcelable {
    /**
     * The maximum number of accounts is reached.
     * @param isMultiAccountEnabled true if multi-account is enabled. If false, the user can only have one account.
     */
    @Parcelize
    data class AccountLimitReached(
        val isMultiAccountEnabled: Boolean,
    ) : LoginLinkError

    /**
     * The account provider of the login link is not allowed.
     * @param accountProviderTitle the title of the account provider of the login link.
     * @param allowedAccountProviderTitles the titles of the account providers the app is allowed to connect to.
     */
    @Parcelize
    data class UnauthorizedAccountProvider(
        val accountProviderTitle: String,
        val allowedAccountProviderTitles: List<String>,
    ) : LoginLinkError

    /**
     * The account provider of the login link requires the Element Pro app.
     * @param accountProviderTitle the title of the account provider of the login link.
     * @param applicationId the application id of the Element Pro app, to open it in the store.
     */
    @Parcelize
    data class ElementProRequired(
        val accountProviderTitle: String,
        val applicationId: String,
    ) : LoginLinkError
}
