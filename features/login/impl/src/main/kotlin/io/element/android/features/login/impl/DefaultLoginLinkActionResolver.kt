/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.login.impl

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import io.element.android.appconfig.AuthenticationConfig
import io.element.android.features.login.api.LoginLinkAction
import io.element.android.features.login.api.LoginLinkActionResolver
import io.element.android.features.login.api.LoginLinkError
import io.element.android.features.login.api.LoginParams
import io.element.android.features.login.impl.accesscontrol.DefaultAccountProviderAccessControl
import io.element.android.features.login.impl.changeserver.AccountProviderAccessException
import io.element.android.libraries.featureflag.api.FeatureFlagService
import io.element.android.libraries.featureflag.api.FeatureFlags
import io.element.android.libraries.matrix.api.accountprovider.AccountProvider
import io.element.android.libraries.matrix.api.core.SessionId
import io.element.android.libraries.sessionstorage.api.SessionStore

@ContributesBinding(AppScope::class)
class DefaultLoginLinkActionResolver(
    private val sessionStore: SessionStore,
    private val featureFlagService: FeatureFlagService,
    private val accountProviderAccessControl: DefaultAccountProviderAccessControl,
) : LoginLinkActionResolver {
    override suspend fun resolve(params: LoginParams): LoginLinkAction {
        val sessions = sessionStore.getAllSessions()
        val latestSessionId = sessions.maxByOrNull { it.lastUsageIndex }?.let { SessionId(it.userId) }
        try {
            accountProviderAccessControl.assertIsAllowedToConnectToAccountProvider(AccountProvider.Generic(params.accountProvider))
        } catch (exception: AccountProviderAccessException.NeedElementProException) {
            return LoginLinkAction.ShowError(
                error = LoginLinkError.ElementProRequired(
                    accountProviderTitle = exception.unauthorisedAccountProviderTitle,
                    applicationId = exception.applicationId,
                ),
                latestSessionId = latestSessionId,
            )
        } catch (exception: AccountProviderAccessException.UnauthorizedAccountProviderException) {
            return LoginLinkAction.ShowError(
                error = LoginLinkError.UnauthorizedAccountProvider(
                    accountProviderTitle = exception.unauthorisedAccountProviderTitle,
                    allowedAccountProviderTitles = exception.authorisedAccountProviderTitles,
                ),
                latestSessionId = latestSessionId,
            )
        }
        if (latestSessionId == null) {
            return LoginLinkAction.Login
        }
        val loginHintMatrixId = params.loginHint?.removePrefix("mxid:")
        val existingAccount = sessions.find { it.userId == loginHintMatrixId }
        if (existingAccount != null) {
            return LoginLinkAction.SwitchToSession(SessionId(existingAccount.userId))
        }
        val isMultiAccountEnabled = featureFlagService.isFeatureEnabled(FeatureFlags.MultiAccount)
        return if (!isMultiAccountEnabled || sessions.size >= AuthenticationConfig.MAX_NUMBER_OF_ACCOUNTS) {
            LoginLinkAction.ShowError(
                error = LoginLinkError.AccountLimitReached(isMultiAccountEnabled = isMultiAccountEnabled),
                latestSessionId = latestSessionId,
            )
        } else {
            LoginLinkAction.AddAccount(latestSessionId)
        }
    }
}
