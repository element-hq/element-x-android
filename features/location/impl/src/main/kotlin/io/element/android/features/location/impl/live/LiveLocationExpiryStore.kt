/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.location.impl.live

import androidx.annotation.VisibleForTesting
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
import io.element.android.libraries.matrix.api.room.location.BeaconId
import io.element.android.libraries.preferences.api.store.PreferenceDataStoreFactory
import kotlinx.coroutines.flow.first
import timber.log.Timber
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Instant

private const val LIVE_LOCATION_EXPIRY_VALUE_SEPARATOR = "="

/**
 * A live location share persisted for a room.
 * @param expiresAt the time at which the share ends.
 * @param beaconId the id of the beacon, or null if it is not known (for instance for the entries persisted by older versions).
 */
data class PersistedLiveLocationShare(
    val expiresAt: Instant,
    val beaconId: BeaconId?,
)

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

    suspend fun getShares(sessionId: SessionId): Map<RoomId, PersistedLiveLocationShare> = runCatchingExceptions {
        val serialized = store(sessionId).data.first()[liveLocationExpiriesKey].orEmpty()
        decode(serialized)
    }.onFailure { error ->
        Timber.e(error, "Failed to decode live location expiry payload")
    }.getOrDefault(emptyMap())

    @VisibleForTesting
    suspend fun getExpiries(sessionId: SessionId): Map<RoomId, Instant> {
        return getShares(sessionId).mapValues { (_, share) -> share.expiresAt }
    }

    suspend fun setExpiry(
        sessionId: SessionId,
        roomId: RoomId,
        expiresAt: Instant,
        beaconId: BeaconId? = null,
    ): Result<Unit> = runCatchingExceptions {
        store(sessionId).edit { prefs ->
            val current = decode(prefs[liveLocationExpiriesKey].orEmpty())
            prefs[liveLocationExpiriesKey] = encode(current + (roomId to PersistedLiveLocationShare(expiresAt, beaconId)))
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

    /**
     * The entries are encoded as `roomId=expiresAtMillis`, optionally followed by `=beaconId`.
     * The beacon id is appended last so that the entries stay readable by the versions which do not know it.
     * The malformed entries are skipped, so that they do not prevent the other ones from being read, nor erase them on the next write.
     */
    private fun decode(serialized: Set<String>): Map<RoomId, PersistedLiveLocationShare> {
        return serialized
            .mapNotNull { entry ->
                runCatchingExceptions {
                    val values = entry.split(LIVE_LOCATION_EXPIRY_VALUE_SEPARATOR, limit = 3)
                    val roomId = RoomId(values[0])
                    val expiresAtMillis = values[1].toLong()
                    val beaconId = values.getOrNull(2)?.let { BeaconId(it) }
                    roomId to PersistedLiveLocationShare(Instant.fromEpochMilliseconds(expiresAtMillis), beaconId)
                }.onFailure {
                    Timber.e(it, "Skipping malformed live location expiry entry")
                }.getOrNull()
            }
            .toMap()
    }

    private fun encode(shares: Map<RoomId, PersistedLiveLocationShare>): Set<String> {
        return shares.entries.map { (roomId, share) ->
            buildString {
                append(roomId.value)
                append(LIVE_LOCATION_EXPIRY_VALUE_SEPARATOR)
                append(share.expiresAt.toEpochMilliseconds())
                share.beaconId?.let {
                    append(LIVE_LOCATION_EXPIRY_VALUE_SEPARATOR)
                    append(it.value)
                }
            }
        }.toSet()
    }
}
