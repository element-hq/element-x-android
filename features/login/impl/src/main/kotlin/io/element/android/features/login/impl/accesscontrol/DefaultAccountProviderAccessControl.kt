/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.login.impl.accesscontrol

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import io.element.android.features.enterprise.api.EnterpriseService
import io.element.android.features.enterprise.api.IsEnterpriseBuild
import io.element.android.features.login.api.accesscontrol.AccountProviderAccessControl
import io.element.android.features.login.impl.changeserver.AccountProviderAccessException
import io.element.android.libraries.matrix.api.accountprovider.AccountProvider

@ContributesBinding(AppScope::class)
class DefaultAccountProviderAccessControl(
    private val isEnterpriseBuild: IsEnterpriseBuild,
    private val enterpriseService: EnterpriseService,
) : AccountProviderAccessControl {
    override suspend fun isAllowedToConnectToAccountProvider(accountProvider: AccountProvider) = try {
        assertIsAllowedToConnectToAccountProvider(
            accountProvider = accountProvider,
        )
        true
    } catch (_: AccountProviderAccessException) {
        false
    }

    @Throws(AccountProviderAccessException::class)
    suspend fun assertIsAllowedToConnectToAccountProvider(
        accountProvider: AccountProvider,
    ) {
        assertElementProIsNotRequired(accountProvider)
        if (enterpriseService.isAllowedToConnectToAccountProvider(accountProvider).not()) {
            throw AccountProviderAccessException.UnauthorizedAccountProviderException(
                unauthorisedAccountProviderTitle = accountProvider.friendlyServerName(),
                authorisedAccountProviderTitles = enterpriseService.accountProviderAllowList()
                    .map { it.friendlyServerName() },
            )
        }
    }

    /**
     * Ensure that the account provider does not enforce the use of Element Pro, when running a non-enterprise build.
     * Contrary to [assertIsAllowedToConnectToAccountProvider], the account provider allow list is not checked.
     */
    @Throws(AccountProviderAccessException.NeedElementProException::class)
    suspend fun assertElementProIsNotRequired(
        accountProvider: AccountProvider,
    ) {
        if (isEnterpriseBuild()) return
        if (enterpriseService.isElementProEnforced(accountProvider.serverNameOrBaseUrl())) {
            throw AccountProviderAccessException.NeedElementProException(
                unauthorisedAccountProviderTitle = accountProvider.friendlyServerName(),
                applicationId = ELEMENT_PRO_APPLICATION_ID,
            )
        }
    }

    companion object {
        const val ELEMENT_PRO_APPLICATION_ID = "io.element.enterprise"
    }
}
