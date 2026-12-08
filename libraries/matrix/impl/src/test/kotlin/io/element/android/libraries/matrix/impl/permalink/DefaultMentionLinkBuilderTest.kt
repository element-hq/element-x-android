/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.impl.permalink

import com.google.common.truth.Truth.assertThat
import io.element.android.libraries.featureflag.api.FeatureFlags
import io.element.android.libraries.featureflag.test.FakeFeatureFlagService
import io.element.android.libraries.matrix.test.A_ROOM_ALIAS
import io.element.android.libraries.matrix.test.A_USER_ID
import io.element.android.libraries.matrix.test.core.aBuildMeta
import io.element.android.libraries.matrix.test.permalink.FakePermalinkBuilder
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test

class DefaultMentionLinkBuilderTest {
    private val permalinkBuilder = FakePermalinkBuilder(
        permalinkForUserLambda = { Result.success("https://matrix.to/#/${it.value}") },
        permalinkForRoomAliasLambda = { Result.success("https://matrix.to/#/${it.value}") },
        matrixUriForUserLambda = { Result.success("matrix:u/${it.value.removePrefix("@")}") },
        matrixUriForRoomAliasLambda = { Result.success("matrix:r/${it.value.removePrefix("#")}") },
    )

    @Test
    fun `when the feature is disabled, matrix to links are built`() = runTest {
        val sut = createDefaultMentionLinkBuilder(isMatrixSchemeEnabled = false)
        runCurrent()
        assertThat(sut.forUser(A_USER_ID).getOrNull()).isEqualTo("https://matrix.to/#/@alice:server.org")
        assertThat(sut.forRoomAlias(A_ROOM_ALIAS).getOrNull()).isEqualTo("https://matrix.to/#/#alias1:domain")
    }

    @Test
    fun `when the feature is enabled, matrix scheme links are built`() = runTest {
        val sut = createDefaultMentionLinkBuilder(isMatrixSchemeEnabled = true)
        runCurrent()
        assertThat(sut.forUser(A_USER_ID).getOrNull()).isEqualTo("matrix:u/alice:server.org")
        assertThat(sut.forRoomAlias(A_ROOM_ALIAS).getOrNull()).isEqualTo("matrix:r/alias1:domain")
    }

    @Test
    fun `when the feature is toggled, the links follow the new value`() = runTest {
        val featureFlagService = FakeFeatureFlagService()
        val sut = createDefaultMentionLinkBuilder(featureFlagService)
        runCurrent()
        assertThat(sut.forUser(A_USER_ID).getOrNull()).isEqualTo("https://matrix.to/#/@alice:server.org")
        featureFlagService.setFeatureEnabled(FeatureFlags.MatrixSchemeLinks, true)
        runCurrent()
        assertThat(sut.forUser(A_USER_ID).getOrNull()).isEqualTo("matrix:u/alice:server.org")
    }

    private fun TestScope.createDefaultMentionLinkBuilder(isMatrixSchemeEnabled: Boolean) = createDefaultMentionLinkBuilder(
        FakeFeatureFlagService(
            initialState = mapOf(FeatureFlags.MatrixSchemeLinks.key to isMatrixSchemeEnabled),
        )
    )

    private fun TestScope.createDefaultMentionLinkBuilder(featureFlagService: FakeFeatureFlagService) = DefaultMentionLinkBuilder(
        permalinkBuilder = permalinkBuilder,
        featureFlagService = featureFlagService,
        buildMeta = aBuildMeta(),
        appCoroutineScope = backgroundScope,
    )
}
