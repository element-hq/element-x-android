/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.location.impl.live

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import io.element.android.libraries.core.extensions.runCatchingExceptions
import io.element.android.libraries.matrix.api.core.RoomId
import io.element.android.libraries.matrix.api.core.SessionId
import io.element.android.libraries.preferences.api.store.PreferenceDataStoreFactory
import kotlinx.coroutines.flow.first
import timber.log.Timber
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Instant

private const val LIVE_LOCATION_EXPIRY_VALUE_SEPARATOR = "="

/**
 * Persists the expiry of the live location shares started on this device, for every session,
 * so that they can be resumed or stopped after the process has been killed.
 */
@Inject
@SingleIn(AppScope::class)
class LiveLocationExpiryStore(
    private val preferenceDataStoreFactory: PreferenceDataStoreFactory,
) {
    private val stores = ConcurrentHashMap<SessionId, DataStore<Preferences>>()
    private val liveLocationExpiriesKey = stringSetPreferencesKey("live_location_expiries")

    private fun store(sessionId: SessionId): DataStore<Preferences> {
        return stores.getOrPut(sessionId) {
            preferenceDataStoreFactory.create(liveLocationDataStoreName(sessionId))
        }
    }

    suspend fun getExpiries(sessionId: SessionId): Map<RoomId, Instant> = runCatchingExceptions {
        val serialized = store(sessionId).data.first()[liveLocationExpiriesKey].orEmpty()
        decode(serialized)
    }.onFailure { error ->
        Timber.e(error, "Failed to decode live location expiry payload")
    }.getOrDefault(emptyMap())

    suspend fun setExpiry(sessionId: SessionId, roomId: RoomId, expiresAt: Instant): Result<Unit> = runCatchingExceptions {
        store(sessionId).edit { prefs ->
            val current = decode(prefs[liveLocationExpiriesKey].orEmpty())
            prefs[liveLocationExpiriesKey] = encode(current + (roomId to expiresAt))
        }
    }

    suspend fun removeExpiry(sessionId: SessionId, roomId: RoomId): Result<Unit> = runCatchingExceptions {
        store(sessionId).edit { prefs ->
            val updated = decode(prefs[liveLocationExpiriesKey].orEmpty()) - roomId
            if (updated.isEmpty()) {
                prefs.remove(liveLocationExpiriesKey)
            } else {
                prefs[liveLocationExpiriesKey] = encode(updated)
            }
        }
    }

    /**
     * Remove all the live location data of the session, including the preferences stored by [LiveLocationStore].
     */
    suspend fun clear(sessionId: SessionId): Result<Unit> = runCatchingExceptions {
        store(sessionId).edit { prefs -> prefs.clear() }
    }

    private fun decode(serialized: Set<String>): Map<RoomId, Instant> {
        return runCatchingExceptions {
            serialized
                .map { it.split(LIVE_LOCATION_EXPIRY_VALUE_SEPARATOR) }
                .associate { values ->
                    val roomId = RoomId(values[0])
                    val expiresAtMillis = values[1].toLong()
                    roomId to Instant.fromEpochMilliseconds(expiresAtMillis)
                }
        }.getOrDefault(emptyMap())
    }

    private fun encode(expiries: Map<RoomId, Instant>): Set<String> {
        return expiries.entries.map { (roomId, expiresAt) ->
            "${roomId.value}$LIVE_LOCATION_EXPIRY_VALUE_SEPARATOR${expiresAt.toEpochMilliseconds()}"
        }.toSet()
    }
}
