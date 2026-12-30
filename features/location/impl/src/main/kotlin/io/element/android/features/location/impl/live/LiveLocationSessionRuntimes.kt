/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.location.impl.live

import io.element.android.libraries.core.extensions.runCatchingExceptions
import io.element.android.libraries.matrix.api.MatrixClient
import io.element.android.libraries.matrix.api.MatrixClientProvider
import io.element.android.libraries.matrix.api.core.RoomId
import io.element.android.libraries.matrix.api.core.SessionId
import io.element.android.libraries.matrix.api.room.JoinedRoom
import io.element.android.libraries.matrix.api.room.location.BeaconId
import io.element.android.libraries.matrix.api.room.location.BeaconInfoUpdate
import io.element.android.libraries.sessionstorage.api.SessionStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.seconds

internal const val ACTIVE_CLIENT_ATTEMPTS = 30
private val ACTIVE_CLIENT_RETRY_DELAY = 1.seconds
private val GET_ROOM_TIMEOUT = 30.seconds

/** The session has been signed out, it will not get a new client. */
internal class SessionUnavailableException(sessionId: SessionId) : IllegalStateException("Session $sessionId is not available anymore")

/**
 * The resources used by the live location shares of a session. They are bound to the [MatrixClient] of the session,
 * so they are released when the client is closed.
 * [generation] is the generation of the session when the runtime has been created, see [LiveLocationSessionRuntimes.generationOf].
 */
internal class SessionRuntime(
    val client: MatrixClient,
    val generation: Long,
) {
    val scope = CoroutineScope(
        client.sessionCoroutineScope.coroutineContext + SupervisorJob(parent = client.sessionCoroutineScope.coroutineContext.job)
    )

    /** The beacons which have been seen live by this runtime. */
    val liveBeaconIds = MutableStateFlow<Set<BeaconId>>(emptySet())

    /** Set to true once [scope] has completed. */
    val isEnded = MutableStateFlow(false)
    val isActive: Boolean get() = scope.coroutineContext.job.isActive
}

/**
 * Provides the active client of each session, and the [SessionRuntime] bound to it.
 *
 * @param onBeaconInfoUpdate called with the updates of the beacons of the user received by a runtime, as long as it is active.
 * @param onRuntimeEnded called when the client of a runtime has been closed, for instance because its cache has been cleared,
 * unless its session has been deleted meanwhile.
 */
internal class LiveLocationSessionRuntimes(
    private val matrixClientProvider: MatrixClientProvider,
    private val sessionStore: SessionStore,
    private val appCoroutineScope: CoroutineScope,
    private val onBeaconInfoUpdate: suspend (SessionRuntime, BeaconInfoUpdate) -> Unit,
    private val onRuntimeEnded: suspend (SessionRuntime) -> Unit,
) {
    private val mutex = Mutex()
    private val runtimes = mutableMapOf<SessionId, SessionRuntime>()

    /**
     * Incremented each time a session is deleted. An operation started before the deletion of its session must not
     * add or persist a share once it completes.
     */
    private val sessionGenerations = ConcurrentHashMap<SessionId, Long>()

    fun generationOf(sessionId: SessionId): Long = sessionGenerations[sessionId] ?: 0L

    /**
     * Increment the generation of the session, which has been deleted.
     */
    fun invalidate(sessionId: SessionId) {
        sessionGenerations.merge(sessionId, 1L, Long::plus)
    }

    /**
     * Forget the runtime of the session, and release it.
     */
    suspend fun remove(sessionId: SessionId) {
        mutex.withLock { runtimes.remove(sessionId) }?.scope?.cancel()
    }

    /**
     * Get the client of the session, waiting for a new one if the cached client has been closed, for instance after
     * its cache has been cleared.
     * Fails with [SessionUnavailableException] if the session is signed out, since no new client will be created.
     */
    suspend fun getActiveClient(sessionId: SessionId, attempts: Int): Result<MatrixClient> {
        repeat(attempts) { attempt ->
            // The client is also closed on logout. In this case, the session is invalidated or removed, do not wait for a new client.
            val session = runCatchingExceptions { sessionStore.getSession(sessionId.value) }.getOrElse { return Result.failure(it) }
            if (session?.isTokenValid != true) return Result.failure(SessionUnavailableException(sessionId))
            val client = matrixClientProvider.getOrRestore(sessionId).getOrElse { return Result.failure(it) }
            if (client.sessionCoroutineScope.isActive) return Result.success(client)
            Timber.d("LiveLocationShareEngine client of $sessionId is closed, waiting for a new one (attempt ${attempt + 1})")
            delay(ACTIVE_CLIENT_RETRY_DELAY)
        }
        return Result.failure(IllegalStateException("No active client for $sessionId"))
    }

    suspend fun getRuntime(sessionId: SessionId, activeClientAttempts: Int = ACTIVE_CLIENT_ATTEMPTS): Result<SessionRuntime> {
        // Get the client outside of the lock, it may wait for a new client to be created.
        val client = getActiveClient(sessionId, activeClientAttempts).getOrElse { return Result.failure(it) }
        return mutex.withLock { getOrCreateRuntime(client) }
    }

    private fun getOrCreateRuntime(client: MatrixClient): Result<SessionRuntime> {
        val sessionId = client.sessionId
        val existing = runtimes[sessionId]
        if (existing != null && existing.client === client && existing.isActive) {
            return Result.success(existing)
        }
        Timber.d("LiveLocationShareEngine creating runtime for $sessionId")
        val runtime = SessionRuntime(client, generationOf(sessionId))
        // Start collecting right away, so that the echo of a beacon started right after the creation of the runtime is received.
        runtime.scope.launch(start = CoroutineStart.UNDISPATCHED) {
            client.ownBeaconInfoUpdates.collect { update -> onBeaconInfoUpdate(runtime, update) }
        }
        runtime.scope.coroutineContext.job.invokeOnCompletion {
            runtime.isEnded.value = true
            appCoroutineScope.launch { onEnded(runtime) }
        }
        runtimes[sessionId] = runtime
        return Result.success(runtime)
    }

    private suspend fun onEnded(runtime: SessionRuntime) {
        val sessionId = runtime.client.sessionId
        mutex.withLock {
            if (runtimes[sessionId] === runtime) runtimes.remove(sessionId)
        }
        // The session has been deleted, there is no new client to move the shares to.
        if (runtime.generation != generationOf(sessionId)) return
        onRuntimeEnded(runtime)
    }
}

/**
 * Get the room, without waiting forever: if the room is not known yet, it waits for the room list to be loaded,
 * which may never happen, for instance when offline.
 */
internal suspend fun MatrixClient.getJoinedRoomWithTimeout(roomId: RoomId): Result<JoinedRoom?> {
    return withTimeoutOrNull(GET_ROOM_TIMEOUT) { runCatchingExceptions { getJoinedRoom(roomId) } }
        ?: Result.failure(IllegalStateException("Timeout while getting room $roomId"))
}

/**
 * Whether the room is joined according to the client. If it cannot be known, the room is considered joined.
 */
internal suspend fun MatrixClient.isRoomJoined(roomId: RoomId): Boolean {
    return getJoinedRoomIds().getOrNull()?.contains(roomId) ?: true
}
