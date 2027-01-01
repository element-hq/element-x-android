/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.enterprise.test

import androidx.compose.ui.graphics.Color
import io.element.android.compound.colors.SemanticColorsLightDark
import io.element.android.features.enterprise.api.BugReportUrl
import io.element.android.features.enterprise.api.EnterpriseService
import io.element.android.libraries.matrix.api.accountprovider.AccountProvider
import io.element.android.libraries.matrix.api.core.SessionId
import io.element.android.libraries.matrix.api.network.HttpClient
import io.element.android.tests.testutils.lambda.lambdaError
import io.element.android.tests.testutils.simulateLongTask
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

class FakeEnterpriseService(
    private val isEnterpriseUserResult: (SessionId) -> Boolean = { lambdaError() },
    private val accountProviderAllowListResult: () -> List<AccountProvider> = { emptyList() },
    private val canConnectToAnyAccountProviderResult: () -> Boolean = { true },
    private val isAllowedToConnectToAccountProviderResult: (AccountProvider) -> Boolean = { lambdaError() },
    initialSemanticColors: SemanticColorsLightDark = SemanticColorsLightDark.default,
    initialBrandColor: Color? = null,
    private val overrideBrandColorResult: (SessionId?, String?) -> Unit = { _, _ -> lambdaError() },
    private val firebasePushGatewayResult: () -> String? = { lambdaError() },
    private val unifiedPushDefaultPushGatewayResult: () -> String? = { lambdaError() },
    private val getNoisyNotificationChannelIdResult: (SessionId?) -> String? = { lambdaError() },
    private val tweakMasUrlResult: (String, HttpClient) -> String = { _, _ -> lambdaError() },
    private val isElementProEnforcedResult: (String) -> Boolean = { lambdaError() },
    private val bugReportUrlFlowResult: ((SessionId?) -> Flow<BugReportUrl>)? = null,
    private val isRecoveryKeyPasswordManagerAllowedResult: () -> Boolean = { lambdaError() },
) : EnterpriseService {
    private val brandColorState = MutableStateFlow(initialBrandColor)
    private val semanticColorsState = MutableStateFlow(initialSemanticColors)

    override suspend fun isEnterpriseUser(sessionId: SessionId): Boolean = simulateLongTask {
        isEnterpriseUserResult(sessionId)
    }

    override suspend fun tweakMasUrl(url: String, httpClient: HttpClient): String = simulateLongTask {
        tweakMasUrlResult(url, httpClient)
    }

    override fun accountProviderAllowList(): List<AccountProvider> {
        return accountProviderAllowListResult()
    }

    override fun canConnectToAnyAccountProvider(): Boolean {
        return canConnectToAnyAccountProviderResult()
    }

    override suspend fun isAllowedToConnectToAccountProvider(accountProvider: AccountProvider): Boolean = simulateLongTask {
        isAllowedToConnectToAccountProviderResult(accountProvider)
    }

    override suspend fun isElementProEnforced(serverName: String): Boolean = simulateLongTask {
        isElementProEnforcedResult(serverName)
    }

    override suspend fun overrideBrandColor(sessionId: SessionId?, brandColor: String?) = simulateLongTask {
        overrideBrandColorResult(sessionId, brandColor)
    }

    override fun brandColorsFlow(sessionId: SessionId?): Flow<Color?> {
        return brandColorState.asStateFlow()
    }

    override fun semanticColorsFlow(sessionId: SessionId?): Flow<SemanticColorsLightDark> {
        return semanticColorsState.asStateFlow()
    }

    override fun firebasePushGateway(): String? {
        return firebasePushGatewayResult()
    }

    override fun unifiedPushDefaultPushGateway(): String? {
        return unifiedPushDefaultPushGatewayResult()
    }

    val bugReportUrlMutableFlow = MutableStateFlow<BugReportUrl>(BugReportUrl.UseDefault)
    override fun bugReportUrlFlow(sessionId: SessionId?): Flow<BugReportUrl> {
        return bugReportUrlFlowResult?.invoke(sessionId) ?: bugReportUrlMutableFlow.asStateFlow()
    }

    override fun getNoisyNotificationChannelId(sessionId: SessionId): String? {
        return getNoisyNotificationChannelIdResult(sessionId)
    }

    override fun isRecoveryKeyPasswordManagerAllowed(): Boolean {
        return isRecoveryKeyPasswordManagerAllowedResult()
    }
}
