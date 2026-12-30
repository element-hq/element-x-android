/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.location.impl.live

import io.element.android.libraries.core.coroutine.withPreviousValue
import io.element.android.libraries.core.extensions.runCatchingExceptions
import io.element.android.libraries.matrix.api.core.RoomId
import io.element.android.libraries.matrix.api.core.SessionId
import io.element.android.libraries.matrix.api.room.JoinedRoom
import io.element.android.libraries.matrix.api.room.location.BeaconId
import io.element.android.libraries.sessionstorage.api.SessionStore
import io.element.android.services.toolbox.api.systemclock.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

private val RESTORE_RETRY_DELAY = 30.seconds

/**
 * Restores the live location shares of [LiveLocationShareEngine] which are not running on an active client: the shares
 * persisted when the process has been killed, the shares of a session which becomes available again, and the shares bound
 * to a client which has been closed. If a share cannot be restored yet, the restoration is retried later.
 *
 * [shares] are the shares running on this device, owned by the engine. [callbacks] are the operations of the engine used to
 * resume and to forget the shares.
 */
internal class LiveLocationShareRestorer(
    private val sessionStore: SessionStore,
    private val expiryStore: LiveLocationExpiryStore,
    private val runtimes: LiveLocationSessionRuntimes,
    private val roomLocks: LiveLocationRoomLocks,
    private val clock: SystemClock,
    private val appCoroutineScope: CoroutineScope,
    private val shares: StateFlow<Map<SessionId, Map<RoomId, ActiveShare>>>,
    private val callbacks: Callbacks,
) {
    interface Callbacks {
        /**
         * Start locally the share which is already started on the server. Called while holding the lock of the room.
         */
        suspend fun addShare(runtime: SessionRuntime, generation: Long, roomId: RoomId, room: JoinedRoom, beaconId: BeaconId?, expiresAt: Instant)

        /**
         * Forget the share locally, without stopping it on the server, and forget its persisted data.
         */
        suspend fun dropShare(sessionId: SessionId, roomId: RoomId)

        /**
         * Forget the share locally, but keep its persisted data.
         */
        fun forgetShare(sessionId: SessionId, roomId: RoomId)

        /**
         * Send the last known location to the share, if any.
         */
        suspend fun sendLastKnownLocation(sessionId: SessionId, roomId: RoomId)

        /**
         * Something started being shared, see [LiveLocationShareEngine.isSharing].
         */
        fun onSharingStarted()
    }

    private val mutablePendingRestores = MutableStateFlow<Map<Pair<SessionId, RoomId>, Int>>(emptyMap())

    /**
     * The shares whose restoration has failed and is being retried, see [scheduleRestore].
     * The value is the number of times a retry has been requested, so that a request received while a retry completes is not lost.
     */
    val pendingRestores: StateFlow<Map<Pair<SessionId, RoomId>, Int>> = mutablePendingRestores.asStateFlow()

    private val restorationMutex = Mutex()

    /** The restoration of the shares done at startup, see [restore]. Guarded by [restorationMutex]. */
    private var restoration: Deferred<Boolean>? = null

    /**
     * Stop retrying to restore the shares of the session, which has been deleted.
     */
    fun clearSession(sessionId: SessionId) {
        mutablePendingRestores.update { pending -> pending.filterKeys { (pendingSessionId, _) -> pendingSessionId != sessionId } }
    }

    /**
     * Restore the shares persisted for every session, for instance after the process has been killed.
     * The shares which have not expired are resumed, the other ones are stopped on the server.
     * The restoration is only done once, the next calls wait for it to complete. If it has failed, it is done again.
     * The shares of a session which becomes available later, for instance once signed in again, are restored at this time.
     */
    suspend fun restore() {
        val deferred = restorationMutex.withLock {
            restoration?.takeUnless { it.hasFailed() }
                ?: appCoroutineScope.async {
                    runCatchingExceptions { restoreShares() }.getOrElse {
                        Timber.e(it, "LiveLocationShareEngine failed to restore the shares")
                        false
                    }
                }.also { restoration = it }
        }
        deferred.await()
    }

    /**
     * Start the restoration of the shares without waiting for it, see [restore].
     */
    fun restoreInBackground() {
        appCoroutineScope.launch { restore() }
    }

    private suspend fun Deferred<Boolean>.hasFailed(): Boolean = isCompleted && !await()

    /**
     * Restore the shares of every session. Returns false if they cannot be read, so that the restoration can be done again.
     */
    private suspend fun restoreShares(): Boolean {
        val sessions = runCatchingExceptions { sessionStore.getAllSessions() }.getOrElse {
            Timber.e(it, "LiveLocationShareEngine failed to get the sessions, cannot restore the shares")
            return false
        }
        // Restore the shares concurrently, so that a share waiting for its client or its room does not delay the other ones.
        // coroutineScope only returns once all the launched restorations have completed.
        coroutineScope {
            sessions.forEach { sessionData ->
                launch { restoreSessionShares(SessionId(sessionData.userId)) }
            }
        }
        return true
    }

    private suspend fun restoreSessionShares(sessionId: SessionId) = coroutineScope {
        val roomIds = runCatchingExceptions { expiryStore.getShares(sessionId).keys }.getOrElse {
            Timber.e(it, "LiveLocationShareEngine failed to get the shares of $sessionId")
            return@coroutineScope
        }
        roomIds.forEach { roomId ->
            launch { restoreShare(sessionId, roomId) }
        }
    }

    /**
     * Restore the shares of the sessions which become available after the start, for instance when signed in again: their
     * restoration has been skipped, see [SessionUnavailableException]. The sessions available at startup are handled by [restore].
     */
    fun observeAvailableSessions() {
        sessionStore.sessionsFlow()
            .map { sessions -> sessions.filter { it.isTokenValid }.map { SessionId(it.userId) }.toSet() }
            .distinctUntilChanged()
            .withPreviousValue()
            .onEach { (previous, sessionIds) ->
                if (previous == null) return@onEach
                (sessionIds - previous).forEach { sessionId ->
                    Timber.d("LiveLocationShareEngine session $sessionId is available, restoring its shares")
                    appCoroutineScope.launch { restoreSessionShares(sessionId) }
                }
            }
            .catch { Timber.e(it, "LiveLocationShareEngine failed to observe the sessions") }
            .launchIn(appCoroutineScope)
    }

    /**
     * Restore the share of the room, see [tryRestoreShare]. If it cannot be restored yet, for instance because no client is
     * available, the restoration is retried later.
     */
    suspend fun restoreShare(sessionId: SessionId, roomId: RoomId) {
        if (tryRestoreShare(sessionId, roomId) == RestoreResult.Retry) {
            scheduleRestore(sessionId, roomId)
        }
    }

    private enum class RestoreResult { Done, Retry }

    /**
     * Resume the share persisted for the room if it has not expired, or stop it on the server.
     * Nothing is done if the share is already running on an active client.
     *
     * The client and the room are retrieved without holding the lock of the room: it may take a while, and the user must be able
     * to start or stop the share meanwhile. The state of the share is checked again once the lock is acquired.
     */
    private suspend fun tryRestoreShare(sessionId: SessionId, roomId: RoomId): RestoreResult = withContext(NonCancellable) {
        runCatchingExceptions {
            val generation = runtimes.generationOf(sessionId)
            if (shareToRestore(sessionId, roomId) == null) return@runCatchingExceptions RestoreResult.Done
            Timber.d("LiveLocationShareEngine restoring share for $sessionId in $roomId")
            val runtime = runtimes.getRuntime(sessionId).getOrElse {
                Timber.e(it, "LiveLocationShareEngine failed to restore session $sessionId")
                return@runCatchingExceptions onRestoreFailure(sessionId, roomId, it)
            }
            val room = runtime.client.getJoinedRoomWithTimeout(roomId).getOrElse {
                Timber.e(it, "LiveLocationShareEngine failed to get room $roomId to restore the share of $sessionId")
                return@runCatchingExceptions onRestoreFailure(sessionId, roomId, it)
            }
            var isResumed = false
            val result = roomLocks.withLock(sessionId, roomId) {
                // The share may have been started, stopped or restored meanwhile.
                val persisted = shareToRestore(sessionId, roomId)
                when {
                    persisted == null -> {
                        room?.close()
                        RestoreResult.Done
                    }
                    // The room factory is destroyed before the client scope is cancelled, so a null room may only mean that the client
                    // is closing: only forget the share if the client confirms that the room is not joined.
                    room == null -> when {
                        !runtime.isActive -> {
                            Timber.w("LiveLocationShareEngine client of $sessionId closed while restoring the share in $roomId")
                            RestoreResult.Retry
                        }
                        !runtime.client.isRoomJoined(roomId) -> {
                            Timber.w("LiveLocationShareEngine room $roomId is not joined anymore, forget the share")
                            callbacks.dropShare(sessionId, roomId)
                            RestoreResult.Done
                        }
                        persisted.isExpired() -> {
                            // The room cannot be retrieved from the active client, so the share cannot be stopped on the server.
                            // It has expired there too: do not retry forever.
                            Timber.w("LiveLocationShareEngine cannot stop expired share for $sessionId in $roomId, forget it")
                            callbacks.dropShare(sessionId, roomId)
                            RestoreResult.Done
                        }
                        else -> {
                            Timber.w("LiveLocationShareEngine room $roomId of $sessionId not available while restoring the share")
                            RestoreResult.Retry
                        }
                    }
                    persisted.isExpired() -> {
                        Timber.d("LiveLocationShareEngine stopping expired share for $sessionId in $roomId")
                        try {
                            room.stopLiveLocationShare().onFailure {
                                Timber.e(it, "LiveLocationShareEngine failed to stop share for $sessionId in $roomId")
                            }
                        } finally {
                            room.close()
                        }
                        callbacks.dropShare(sessionId, roomId)
                        RestoreResult.Done
                    }
                    else -> {
                        Timber.d("LiveLocationShareEngine resuming share for $sessionId in $roomId")
                        // The beacon was live when the share was persisted, after its start: a non live update received from now on
                        // means that it has been stopped, for instance from another device.
                        persisted.beaconId?.let { beaconId -> runtime.liveBeaconIds.update { it + beaconId } }
                        // The share is already started on the server, only start it locally.
                        callbacks.addShare(runtime, generation, roomId, room, beaconId = persisted.beaconId, expiresAt = persisted.expiresAt)
                        isResumed = true
                        RestoreResult.Done
                    }
                }
            }
            if (isResumed) {
                // Send the last known location right away: with the minimum distance between updates, a user who does not move
                // may not receive a new location for a while.
                callbacks.sendLastKnownLocation(sessionId, roomId)
            }
            result
        }.getOrElse {
            Timber.e(it, "LiveLocationShareEngine failed to restore share for $sessionId in $roomId")
            RestoreResult.Done
        }
    }

    /**
     * The client or the room needed to restore the share cannot be retrieved.
     */
    private suspend fun onRestoreFailure(sessionId: SessionId, roomId: RoomId, error: Throwable): RestoreResult {
        return roomLocks.withLock(sessionId, roomId) {
            val persisted = shareToRestore(sessionId, roomId) ?: return@withLock RestoreResult.Done
            when {
                persisted.isExpired() -> {
                    // The share cannot be stopped on the server, it will expire there too.
                    Timber.w("LiveLocationShareEngine cannot stop expired share for $sessionId in $roomId, forget it")
                    callbacks.dropShare(sessionId, roomId)
                    RestoreResult.Done
                }
                error is SessionUnavailableException -> {
                    // The session is signed out, the share can neither be resumed nor stopped on the server. Forget the local share,
                    // if any, and keep the persisted one: it is restored if the session becomes available again, stopped on a next
                    // start once expired, or cleared with the session.
                    callbacks.forgetShare(sessionId, roomId)
                    RestoreResult.Done
                }
                // The share is still live on the server. Keep the local share, if any, so that it is still displayed and can be
                // stopped by the user, and try again later.
                else -> RestoreResult.Retry
            }
        }
    }

    /**
     * The share of the room which needs to be restored, if any: the share is persisted, but is not running on an active client.
     * Fallback to the share bound to a closed client, in case its expiry could not be persisted.
     */
    private suspend fun shareToRestore(sessionId: SessionId, roomId: RoomId): PersistedLiveLocationShare? {
        val current = shares.value[sessionId]?.get(roomId)
        if (current != null && current.runtime.isActive) return null
        return expiryStore.getShares(sessionId)[roomId]
            ?: current?.let { PersistedLiveLocationShare(expiresAt = it.expiresAt, beaconId = it.beaconId.value) }
    }

    private fun PersistedLiveLocationShare.isExpired(): Boolean = expiresAt.toEpochMilliseconds() <= clock.epochMillis()

    /**
     * Retry to restore the share of the room later. The retries stop once the share is resumed, stopped, or expired.
     * While retrying, the service keeps running, see [LiveLocationShareEngine.isSharing].
     */
    private fun scheduleRestore(sessionId: SessionId, roomId: RoomId) {
        val key = sessionId to roomId
        var isAlreadyScheduled = false
        var wasSharing = false
        mutablePendingRestores.update { pending ->
            isAlreadyScheduled = key in pending
            wasSharing = shares.value.isNotEmpty() || pending.isNotEmpty()
            pending + (key to (pending[key] ?: 0) + 1)
        }
        if (!wasSharing) callbacks.onSharingStarted()
        if (isAlreadyScheduled) return
        appCoroutineScope.launch {
            do {
                Timber.w("LiveLocationShareEngine retrying to restore the share for $sessionId in $roomId in $RESTORE_RETRY_DELAY")
                delay(RESTORE_RETRY_DELAY)
                val requests = pendingRestores.value[key]
                val isDone = tryRestoreShare(sessionId, roomId) == RestoreResult.Done && removePendingRestore(key, requests)
            } while (!isDone)
        }
    }

    /**
     * Remove the pending restoration, unless another retry has been requested since [requests] were counted: it may have failed
     * for another reason, so the share must be restored again.
     * Returns true if the pending restoration has been removed.
     */
    private fun removePendingRestore(key: Pair<SessionId, RoomId>, requests: Int?): Boolean {
        var isRemoved = false
        mutablePendingRestores.update { pending ->
            isRemoved = pending[key] == requests
            if (isRemoved) pending - key else pending
        }
        return isRemoved
    }
}
