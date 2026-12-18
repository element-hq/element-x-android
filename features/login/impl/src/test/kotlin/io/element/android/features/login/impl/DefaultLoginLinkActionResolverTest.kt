/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.login.impl

import com.google.common.truth.Truth.assertThat
import io.element.android.appconfig.AuthenticationConfig
import io.element.android.features.enterprise.test.FakeEnterpriseService
import io.element.android.features.login.api.LoginLinkAction
import io.element.android.features.login.api.LoginLinkError
import io.element.android.features.login.api.LoginParams
import io.element.android.features.login.impl.accesscontrol.DefaultAccountProviderAccessControl
import io.element.android.libraries.featureflag.api.FeatureFlags
import io.element.android.libraries.featureflag.test.FakeFeatureFlagService
import io.element.android.libraries.matrix.api.accountprovider.AccountProvider
import io.element.android.libraries.matrix.api.core.SessionId
import io.element.android.libraries.sessionstorage.api.SessionData
import io.element.android.libraries.sessionstorage.test.InMemorySessionStore
import io.element.android.libraries.sessionstorage.test.aSessionData
import io.element.android.tests.testutils.lambda.lambdaRecorder
import io.element.android.tests.testutils.lambda.value
import kotlinx.coroutines.test.runTest
import org.junit.Test

private val A_LOGIN_PARAMS = LoginParams(
    accountProvider = "example.com",
    loginHint = "mxid:@alice:example.com",
)

private val AN_UNAUTHORIZED_ACCOUNT_PROVIDER_ERROR = LoginLinkError.UnauthorizedAccountProvider(
    accountProviderTitle = "example.com",
    allowedAccountProviderTitles = listOf("element.io", "matrix.org"),
)

class DefaultLoginLinkActionResolverTest {
    @Test
    fun `when the account provider is not allowed and there is no session, then the error is shown`() = runTest {
        val isAllowedResult = lambdaRecorder<AccountProvider, Boolean> { false }
        val sut = createResolver(
            sessions = emptyList(),
            isAllowedToConnectToAccountProviderResult = isAllowedResult,
        )
        assertThat(sut.resolve(A_LOGIN_PARAMS)).isEqualTo(
            LoginLinkAction.ShowError(
                error = AN_UNAUTHORIZED_ACCOUNT_PROVIDER_ERROR,
                latestSessionId = null,
            )
        )
        isAllowedResult.assertions().isCalledOnce().with(value(AccountProvider.Generic("example.com")))
    }

    @Test
    fun `when the account provider is not allowed and there are sessions, then the error is shown on top of the latest one`() = runTest {
        val sut = createResolver(
            sessions = aSessionDataList(2),
            isAllowedToConnectToAccountProviderResult = { false },
        )
        assertThat(sut.resolve(A_LOGIN_PARAMS)).isEqualTo(
            LoginLinkAction.ShowError(
                error = AN_UNAUTHORIZED_ACCOUNT_PROVIDER_ERROR,
                latestSessionId = SessionId("@user1:example.com"),
            )
        )
    }

    @Test
    fun `when the account provider requires Element Pro, then the error is shown`() = runTest {
        val sut = createResolver(
            isElementProEnforced = true,
        )
        assertThat(sut.resolve(A_LOGIN_PARAMS)).isEqualTo(
            LoginLinkAction.ShowError(
                error = LoginLinkError.ElementProRequired(
                    accountProviderTitle = "example.com",
                    applicationId = DefaultAccountProviderAccessControl.ELEMENT_PRO_APPLICATION_ID,
                ),
                latestSessionId = SessionId("@bob:example.com"),
            )
        )
    }

    @Test
    fun `when there is no session, then the login flow starts`() = runTest {
        val sut = createResolver(sessions = emptyList())
        assertThat(sut.resolve(A_LOGIN_PARAMS)).isEqualTo(LoginLinkAction.Login)
    }

    @Test
    fun `when the login hint matches an existing session, then switch to this session`() = runTest {
        listOf(true, false).forEach { isMultiAccountEnabled ->
            val sut = createResolver(
                sessions = listOf(
                    aSessionData(sessionId = "@bob:example.com", lastUsageIndex = 1),
                    aSessionData(sessionId = "@alice:example.com", lastUsageIndex = 0),
                ),
                isMultiAccountEnabled = isMultiAccountEnabled,
            )
            assertThat(sut.resolve(A_LOGIN_PARAMS)).isEqualTo(LoginLinkAction.SwitchToSession(SessionId("@alice:example.com")))
        }
    }

    @Test
    fun `when multi account is disabled and the login hint does not match, then the account limit is shown`() = runTest {
        val sut = createResolver(
            sessions = listOf(aSessionData(sessionId = "@bob:example.com")),
            isMultiAccountEnabled = false,
        )
        assertThat(sut.resolve(A_LOGIN_PARAMS)).isEqualTo(
            LoginLinkAction.ShowError(
                error = LoginLinkError.AccountLimitReached(isMultiAccountEnabled = false),
                latestSessionId = SessionId("@bob:example.com"),
            )
        )
    }

    @Test
    fun `when multi account is disabled and there is no login hint, then the account limit is shown`() = runTest {
        val sut = createResolver(
            sessions = listOf(aSessionData(sessionId = "@alice:example.com")),
            isMultiAccountEnabled = false,
        )
        assertThat(sut.resolve(A_LOGIN_PARAMS.copy(loginHint = null))).isEqualTo(
            LoginLinkAction.ShowError(
                error = LoginLinkError.AccountLimitReached(isMultiAccountEnabled = false),
                latestSessionId = SessionId("@alice:example.com"),
            )
        )
    }

    @Test
    fun `when the maximum number of accounts is reached, then the account limit is shown`() = runTest {
        val sut = createResolver(
            sessions = aSessionDataList(AuthenticationConfig.MAX_NUMBER_OF_ACCOUNTS),
            isMultiAccountEnabled = true,
        )
        assertThat(sut.resolve(A_LOGIN_PARAMS)).isEqualTo(
            LoginLinkAction.ShowError(
                error = LoginLinkError.AccountLimitReached(isMultiAccountEnabled = true),
                latestSessionId = SessionId("@user${AuthenticationConfig.MAX_NUMBER_OF_ACCOUNTS - 1}:example.com"),
            )
        )
    }

    @Test
    fun `when the maximum number of accounts is not reached, then an account can be added`() = runTest {
        val sut = createResolver(
            sessions = aSessionDataList(AuthenticationConfig.MAX_NUMBER_OF_ACCOUNTS - 1),
            isMultiAccountEnabled = true,
        )
        assertThat(sut.resolve(A_LOGIN_PARAMS)).isEqualTo(
            LoginLinkAction.AddAccount(
                latestSessionId = SessionId("@user${AuthenticationConfig.MAX_NUMBER_OF_ACCOUNTS - 2}:example.com"),
            )
        )
    }

    private fun aSessionDataList(count: Int) = List(count) { index ->
        aSessionData(sessionId = "@user$index:example.com", lastUsageIndex = index.toLong())
    }

    private fun createResolver(
        sessions: List<SessionData> = listOf(aSessionData(sessionId = "@bob:example.com")),
        isMultiAccountEnabled: Boolean = true,
        isElementProEnforced: Boolean = false,
        isAllowedToConnectToAccountProviderResult: (AccountProvider) -> Boolean = { true },
    ) = DefaultLoginLinkActionResolver(
        sessionStore = InMemorySessionStore(initialList = sessions),
        featureFlagService = FakeFeatureFlagService(mapOf(FeatureFlags.MultiAccount.key to isMultiAccountEnabled)),
        accountProviderAccessControl = DefaultAccountProviderAccessControl(
            enterpriseService = FakeEnterpriseService(
                isElementProEnforcedResult = { isElementProEnforced },
                isAllowedToConnectToAccountProviderResult = isAllowedToConnectToAccountProviderResult,
                accountProviderAllowListResult = { listOf(AccountProvider.Generic("element.io"), AccountProvider.Generic("matrix.org")) },
            ),
        ),
    )
}
