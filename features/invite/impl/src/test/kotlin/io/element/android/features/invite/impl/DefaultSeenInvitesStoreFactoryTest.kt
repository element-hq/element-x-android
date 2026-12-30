/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.invite.impl

import com.google.common.truth.Truth.assertThat
import io.element.android.libraries.matrix.api.core.RoomId
import io.element.android.libraries.matrix.api.core.SessionId
import io.element.android.libraries.sessionstorage.test.observer.FakeSessionObserver
import io.element.android.tests.testutils.robolectric.RobolectricTest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import kotlin.time.Duration.Companion.seconds

class DefaultSeenInvitesStoreFactoryTest : RobolectricTest() {
    @Test
    fun `getOrCreate returns the cached store while the session is alive`() = runTest {
        val factory = createFactory()
        val sessionId = SessionId("@alice:example.com")
        val sessionScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val store = factory.getOrCreate(sessionId, sessionScope)
            assertThat(factory.getOrCreate(sessionId, sessionScope)).isSameInstanceAs(store)
        } finally {
            sessionScope.cancel()
        }
    }

    @Test
    fun `session deletion evicts the cached store and clears its data`() = runTest {
        val sessionObserver = FakeSessionObserver()
        val factory = createFactory(sessionObserver)
        val sessionId = SessionId("@alice:example.com")
        val roomId = RoomId("!room:example.com")

        val firstSessionScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val firstStore = factory.getOrCreate(sessionId, firstSessionScope)
        firstStore.markAsSeen(roomId)
        assertThat(firstStore.seenRoomIds().first()).containsExactly(roomId)

        // Signing out cancels the session coroutine scope and deletes the session data.
        firstSessionScope.cancel()
        sessionObserver.onSessionDeleted(sessionId.value, wasLastSession = true)

        // Signing back in as the same user in the same process must produce a fresh, usable store.
        val secondSessionScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val secondStore = factory.getOrCreate(sessionId, secondSessionScope)
            assertThat(secondStore).isNotSameInstanceAs(firstStore)
            assertThat(secondStore.seenRoomIds().first()).isEmpty()
            // Regression check: with the stale cached store this edit would suspend forever.
            // Run on a real dispatcher so the timeout uses real time, not runTest's virtual time.
            withContext(Dispatchers.Default.limitedParallelism(1)) {
                withTimeout(10.seconds) {
                    secondStore.markAsSeen(roomId)
                }
            }
            assertThat(secondStore.seenRoomIds().first()).containsExactly(roomId)
        } finally {
            secondSessionScope.cancel()
        }
    }

    @Test
    fun `deleting another session keeps the cached store and its data`() = runTest {
        val sessionObserver = FakeSessionObserver()
        val factory = createFactory(sessionObserver)
        val sessionId = SessionId("@alice:example.com")
        val roomId = RoomId("!room:example.com")
        val sessionScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val store = factory.getOrCreate(sessionId, sessionScope)
            store.markAsSeen(roomId)

            sessionObserver.onSessionDeleted("@bob:example.com", wasLastSession = false)

            val cachedStore = factory.getOrCreate(sessionId, sessionScope)
            assertThat(cachedStore).isSameInstanceAs(store)
            assertThat(cachedStore.seenRoomIds().first()).containsExactly(roomId)
        } finally {
            sessionScope.cancel()
        }
    }

    private fun createFactory(
        sessionObserver: FakeSessionObserver = FakeSessionObserver(),
    ) = DefaultSeenInvitesStoreFactory(
        context = RuntimeEnvironment.getApplication(),
        sessionObserver = sessionObserver,
    )
}
