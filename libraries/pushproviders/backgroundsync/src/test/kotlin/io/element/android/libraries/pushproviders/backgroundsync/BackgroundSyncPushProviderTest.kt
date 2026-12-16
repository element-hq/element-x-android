/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.pushproviders.backgroundsync

import com.google.common.truth.Truth.assertThat
import io.element.android.libraries.matrix.test.A_SESSION_ID
import io.element.android.libraries.matrix.test.A_SESSION_ID_2
import io.element.android.libraries.matrix.test.FakeMatrixClient
import io.element.android.services.toolbox.test.strings.FakeStringProvider
import kotlinx.coroutines.test.runTest
import org.junit.Test

class BackgroundSyncPushProviderTest {
    @Test
    fun `the provider always has a single distributor`() {
        val provider = createProvider()
        assertThat(provider.name).isEqualTo(BackgroundSyncConfig.NAME)
        assertThat(provider.index).isEqualTo(BackgroundSyncConfig.INDEX)
        assertThat(provider.supportMultipleDistributors).isFalse()
        assertThat(provider.getDistributors().map { it.value }).containsExactly(BackgroundSyncConfig.DISTRIBUTOR_VALUE)
        assertThat(provider.canRotateToken()).isFalse()
    }

    @Test
    fun `registering adds the session to the store, unregistering removes it`() = runTest {
        val store = InMemoryBackgroundSyncStore(initialSessionIds = setOf(A_SESSION_ID_2))
        val provider = createProvider(store)
        val matrixClient = FakeMatrixClient(sessionId = A_SESSION_ID)
        assertThat(provider.getCurrentDistributor(A_SESSION_ID)).isNull()
        assertThat(provider.getCurrentDistributorValue(A_SESSION_ID)).isNull()

        assertThat(provider.registerWith(matrixClient, provider.getDistributors().first()).isSuccess).isTrue()
        assertThat(store.sessionIds.value).containsExactly(A_SESSION_ID, A_SESSION_ID_2)
        assertThat(provider.getCurrentDistributor(A_SESSION_ID)).isEqualTo(provider.getDistributors().first())
        assertThat(provider.getCurrentDistributorValue(A_SESSION_ID)).isEqualTo(BackgroundSyncConfig.DISTRIBUTOR_VALUE)

        assertThat(provider.unregister(matrixClient).isSuccess).isTrue()
        assertThat(store.sessionIds.value).containsExactly(A_SESSION_ID_2)
        assertThat(provider.getCurrentDistributor(A_SESSION_ID)).isNull()
    }

    @Test
    fun `deleting a session removes it from the store`() = runTest {
        val store = InMemoryBackgroundSyncStore(initialSessionIds = setOf(A_SESSION_ID))
        val provider = createProvider(store)
        provider.onSessionDeleted(A_SESSION_ID)
        assertThat(store.sessionIds.value).isEmpty()
    }

    @Test
    fun `there is no push config`() = runTest {
        val provider = createProvider(InMemoryBackgroundSyncStore(initialSessionIds = setOf(A_SESSION_ID)))
        assertThat(provider.getPushConfig(A_SESSION_ID)).isNull()
    }

    private fun createProvider(
        store: BackgroundSyncStore = InMemoryBackgroundSyncStore(),
    ) = BackgroundSyncPushProvider(
        stringProvider = FakeStringProvider(),
        backgroundSyncStore = store,
    )
}
