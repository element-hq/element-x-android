/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.location.impl.store

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import com.google.common.truth.Truth.assertThat
import io.element.android.features.location.impl.live.LiveLocationExpiryStore
import io.element.android.libraries.matrix.api.core.RoomId
import io.element.android.libraries.matrix.test.A_ROOM_ID
import io.element.android.libraries.matrix.test.A_SESSION_ID
import io.element.android.libraries.matrix.test.A_SESSION_ID_2
import io.element.android.libraries.preferences.api.store.PreferenceDataStoreFactory
import io.element.android.libraries.preferences.test.FakePreferenceDataStoreFactory
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.time.Instant

class LiveLocationExpiryStoreTest {
    private val store = LiveLocationExpiryStore(
        preferenceDataStoreFactory = FakePreferenceDataStoreFactory(),
    )

    @Test
    fun `can persist and read expiry per room`() = runTest {
        store.setExpiry(A_SESSION_ID, A_ROOM_ID, Instant.fromEpochMilliseconds(1_000L)).getOrThrow()

        assertThat(store.getExpiries(A_SESSION_ID))
            .containsExactly(A_ROOM_ID, Instant.fromEpochMilliseconds(1_000L))
    }

    @Test
    fun `expiries are isolated per session`() = runTest {
        store.setExpiry(A_SESSION_ID, A_ROOM_ID, Instant.fromEpochMilliseconds(1_000L)).getOrThrow()

        assertThat(store.getExpiries(A_SESSION_ID_2)).isEmpty()
    }

    @Test
    fun `removing one expiry leaves others untouched`() = runTest {
        val otherRoomId = RoomId("!other:server")

        store.setExpiry(A_SESSION_ID, A_ROOM_ID, Instant.fromEpochMilliseconds(1_000L)).getOrThrow()
        store.setExpiry(A_SESSION_ID, otherRoomId, Instant.fromEpochMilliseconds(2_000L)).getOrThrow()
        store.removeExpiry(A_SESSION_ID, A_ROOM_ID).getOrThrow()

        assertThat(store.getExpiries(A_SESSION_ID))
            .containsExactly(otherRoomId, Instant.fromEpochMilliseconds(2_000L))
    }

    @Test
    fun `setting expiry twice replaces the existing room value`() = runTest {
        store.setExpiry(A_SESSION_ID, A_ROOM_ID, Instant.fromEpochMilliseconds(1_000L)).getOrThrow()
        store.setExpiry(A_SESSION_ID, A_ROOM_ID, Instant.fromEpochMilliseconds(2_000L)).getOrThrow()

        assertThat(store.getExpiries(A_SESSION_ID))
            .containsExactly(A_ROOM_ID, Instant.fromEpochMilliseconds(2_000L))
    }

    @Test
    fun `clear removes the expiries of the session only`() = runTest {
        store.setExpiry(A_SESSION_ID, A_ROOM_ID, Instant.fromEpochMilliseconds(1_000L)).getOrThrow()
        store.setExpiry(A_SESSION_ID_2, A_ROOM_ID, Instant.fromEpochMilliseconds(2_000L)).getOrThrow()

        store.clear(A_SESSION_ID).getOrThrow()

        assertThat(store.getExpiries(A_SESSION_ID)).isEmpty()
        assertThat(store.getExpiries(A_SESSION_ID_2))
            .containsExactly(A_ROOM_ID, Instant.fromEpochMilliseconds(2_000L))
    }

    @Test
    fun `malformed expiry payload returns empty map`() = runTest {
        val store = LiveLocationExpiryStore(
            preferenceDataStoreFactory = createMalformedExpiryPreferenceDataStoreFactory(),
        )

        assertThat(store.getExpiries(A_SESSION_ID)).isEmpty()
    }

    private fun createMalformedExpiryPreferenceDataStoreFactory(): PreferenceDataStoreFactory {
        return object : PreferenceDataStoreFactory {
            override fun create(name: String): DataStore<Preferences> {
                var preferences: Preferences = mutablePreferencesOf(
                    stringPreferencesKey("live_location_expiries") to "not valid"
                )
                return object : DataStore<Preferences> {
                    override val data: Flow<Preferences>
                        get() = flowOf(preferences)

                    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
                        preferences = transform(preferences)
                        return preferences
                    }
                }
            }
        }
    }
}
