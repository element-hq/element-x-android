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
import io.element.android.libraries.matrix.test.AN_EVENT_ID
import io.element.android.libraries.matrix.test.A_USER_ID
import io.element.android.libraries.matrix.test.permalink.FakePermalinkBuilder
import io.element.android.libraries.matrix.test.room.FakeBaseRoom
import kotlinx.coroutines.test.runTest
import org.junit.Test

class DefaultShareableLinkBuilderTest {
    private val permalinkBuilder = FakePermalinkBuilder(
        permalinkForUserLambda = { Result.success("https://matrix.to/#/${it.value}") },
        matrixUriForUserLambda = { Result.success("matrix:u/${it.value.removePrefix("@")}") },
    )
    private val room = FakeBaseRoom(
        roomPermalinkResult = { Result.success("https://matrix.to/#/!room:server.org") },
        eventPermalinkResult = { Result.success("https://matrix.to/#/!room:server.org/${it.value}") },
        roomMatrixUriResult = { Result.success("matrix:roomid/room:server.org") },
        eventMatrixUriResult = { Result.success("matrix:roomid/room:server.org/e/${it.value.removePrefix("$")}") },
    )

    @Test
    fun `when the feature is disabled, matrix to links are built`() = runTest {
        val sut = createDefaultShareableLinkBuilder(isMatrixSchemeEnabled = false)
        assertThat(sut.forUser(A_USER_ID).getOrNull()).isEqualTo("https://matrix.to/#/@alice:server.org")
        assertThat(sut.forRoom(room).getOrNull()).isEqualTo("https://matrix.to/#/!room:server.org")
        assertThat(sut.forEvent(room, AN_EVENT_ID).getOrNull()).isEqualTo("https://matrix.to/#/!room:server.org/\$anEventId")
    }

    @Test
    fun `when the feature is enabled, matrix scheme links are built`() = runTest {
        val sut = createDefaultShareableLinkBuilder(isMatrixSchemeEnabled = true)
        assertThat(sut.forUser(A_USER_ID).getOrNull()).isEqualTo("matrix:u/alice:server.org")
        assertThat(sut.forRoom(room).getOrNull()).isEqualTo("matrix:roomid/room:server.org")
        assertThat(sut.forEvent(room, AN_EVENT_ID).getOrNull()).isEqualTo("matrix:roomid/room:server.org/e/anEventId")
    }

    @Test
    fun `when the feature is disabled by default, matrix to links are built`() = runTest {
        val sut = DefaultShareableLinkBuilder(
            permalinkBuilder = permalinkBuilder,
            featureFlagService = FakeFeatureFlagService(),
        )
        assertThat(sut.forUser(A_USER_ID).getOrNull()).isEqualTo("https://matrix.to/#/@alice:server.org")
    }

    private fun createDefaultShareableLinkBuilder(isMatrixSchemeEnabled: Boolean) = DefaultShareableLinkBuilder(
        permalinkBuilder = permalinkBuilder,
        featureFlagService = FakeFeatureFlagService(
            initialState = mapOf(FeatureFlags.MatrixSchemeLinks.key to isMatrixSchemeEnabled),
        ),
    )
}
