/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.location.impl.live

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import io.element.android.features.location.api.Location
import io.element.android.features.location.impl.live.service.LiveLocationSharingService
import io.element.android.libraries.core.coroutine.mapState
import io.element.android.libraries.core.extensions.runCatchingExceptions
import io.element.android.libraries.di.annotations.AppCoroutineScope
import io.element.android.libraries.di.annotations.ApplicationContext
import io.element.android.libraries.matrix.api.MatrixClient
import io.element.android.libraries.matrix.api.MatrixClientProvider
import io.element.android.libraries.matrix.api.core.RoomId
import io.element.android.libraries.matrix.api.core.SessionId
import io.element.android.libraries.matrix.api.room.JoinedRoom
import io.element.android.libraries.matrix.api.room.location.BeaconId
import io.element.android.libraries.matrix.api.room.location.BeaconInfoUpdate
import io.element.android.libraries.matrix.api.room.location.LiveLocationException
import io.element.android.libraries.sessionstorage.api.SessionStore
import io.element.android.libraries.sessionstorage.api.observer.SessionListener
import io.element.android.libraries.sessionstorage.api.observer.SessionObserver
import io.element.android.services.toolbox.api.systemclock.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber
import kotlin.concurrent.atomics.AtomicLong
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

private val THROTTLE_WINDOW = 3.seconds

/**
 * Owns all the live location shares running on this device, for every session.
 *
 * It lives as long as the application, independently of the session displayed in the UI, so that switching account
 * does not affect the shares of the other accounts. The session-scoped [io.element.android.features.location.api.live.ActiveLiveLocationShareManager]
 * is a stateless view on this engine.
 *
 * It starts [LiveLocationSharingService] when the first share starts, and stops it when the last share ends.
 */
@OptIn(ExperimentalAtomicApi::class)
@SingleIn(AppScope::class)
class LiveLocationShareEngine internal constructor(
    private val matrixClientProvider: MatrixClientProvider,
    private val expiryStore: LiveLocationExpiryStore,
    private val sessionStore: SessionStore,
    sessionObserver: SessionObserver,
    private val clock: SystemClock,
    private val appCoroutineScope: CoroutineScope,
    private val startService: () -> Unit,
    private val stopService: () -> Unit,
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        @AppCoroutineScope appCoroutineScope: CoroutineScope,
        matrixClientProvider: MatrixClientProvider,
        expiryStore: LiveLocationExpiryStore,
        sessionStore: SessionStore,
        sessionObserver: SessionObserver,
        clock: SystemClock,
    ) : this(
        matrixClientProvider = matrixClientProvider,
        expiryStore = expiryStore,
        sessionStore = sessionStore,
        sessionObserver = sessionObserver,
        clock = clock,
        appCoroutineScope = appCoroutineScope,
        startService = {
            ContextCompat.startForegroundService(context, Intent(context, LiveLocationSharingService::class.java))
        },
        stopService = {
            context.stopService(Intent(context, LiveLocationSharingService::class.java))
        },
    )

    /**
     * A live location share started on this device.
     * @param beaconId the id of the beacon, or null if the share has been restored and the id is not known.
     * @param expiresAt the time at which the share ends.
     * @param room the room handle used to send the locations, closed when the share ends.
     * @param timeoutJob the job stopping the share when it expires.
     */
    private data class ActiveShare(
        val beaconId: BeaconId?,
        val expiresAt: Instant,
        val room: JoinedRoom,
        val timeoutJob: Job,
    )

    /**
     * The resources used by the shares of a session. They are bound to the [MatrixClient] of the session,
     * so they are released when the client is closed.
     */
    private class SessionRuntime(
        val client: MatrixClient,
    ) {
        val scope = CoroutineScope(
            client.sessionCoroutineScope.coroutineContext + SupervisorJob(parent = client.sessionCoroutineScope.coroutineContext.job)
        )
        val liveBeaconIds = MutableStateFlow<Set<BeaconId>>(emptySet())
        val isActive: Boolean get() = scope.coroutineContext.job.isActive
    }

    private val runtimesMutex = Mutex()
    private val runtimes = mutableMapOf<SessionId, SessionRuntime>()
    private val shares = MutableStateFlow<Map<SessionId, Map<RoomId, ActiveShare>>>(emptyMap())

    private val restoration by lazy {
        appCoroutineScope.async { restoreShares() }
    }

    private val lastDispatchMillis = AtomicLong(0L)
    private val lastKnownLocation = AtomicReference<Location?>(null)

    /** True while at least one share is active on this device, for any session. */
    val isSharing: StateFlow<Boolean> = shares.mapState { it.isNotEmpty() }

    private val sessionListener = object : SessionListener {
        override suspend fun onSessionDeleted(userId: String, wasLastSession: Boolean) {
            clearSession(SessionId(userId))
        }
    }

    init {
        sessionObserver.addListener(sessionListener)
        shares
            .map { it.isNotEmpty() }
            .distinctUntilChanged()
            // Do not stop the service before anything has been shared, it may be starting to restore the shares.
            .dropWhile { isSharing -> !isSharing }
            .onEach { isSharing ->
                if (isSharing) {
                    Timber.d("LiveLocationShareEngine starting service")
                    runCatchingExceptions(startService).onFailure {
                        Timber.e(it, "Failed to start live location sharing service")
                    }
                } else {
                    Timber.d("LiveLocationShareEngine stopping service (no more shares)")
                    lastKnownLocation.store(null)
                    runCatchingExceptions(stopService).onFailure {
                        Timber.e(it, "Failed to stop live location sharing service")
                    }
                }
            }
            .launchIn(appCoroutineScope)
    }

    /**
     * Restore the shares persisted for every session, for instance after the process has been killed.
     * The shares which have not expired are resumed, the other ones are stopped on the server.
     * The restoration is only done once, the next calls wait for it to complete.
     */
    suspend fun restore() {
        restoration.await()
    }

    private suspend fun restoreShares() {
        val now = Instant.fromEpochMilliseconds(clock.epochMillis())
        val sessions = runCatchingExceptions { sessionStore.getAllSessions() }.getOrElse {
            Timber.e(it, "LiveLocationShareEngine failed to get the sessions, cannot restore the shares")
            return
        }
        sessions.forEach { sessionData ->
            val sessionId = SessionId(sessionData.userId)
            expiryStore.getExpiries(sessionId).forEach { (roomId, expiresAt) ->
                if (expiresAt > now) {
                    resumeShare(sessionId, roomId, expiresAt)
                } else {
                    Timber.d("LiveLocationShareEngine stopping expired share for $sessionId in $roomId")
                    stopShare(sessionId, roomId)
                }
            }
        }
    }

    private suspend fun resumeShare(sessionId: SessionId, roomId: RoomId, expiresAt: Instant) = withContext(NonCancellable) {
        if (shares.value[sessionId]?.containsKey(roomId) == true) return@withContext
        Timber.d("LiveLocationShareEngine resuming share for $sessionId in $roomId")
        val runtime = getRuntime(sessionId).getOrElse {
            Timber.e(it, "LiveLocationShareEngine failed to restore session $sessionId")
            return@withContext
        }
        val room = runtime.client.getJoinedRoom(roomId)
        if (room == null) {
            Timber.w("LiveLocationShareEngine room $roomId not found, forget the share")
            expiryStore.removeExpiry(sessionId, roomId)
            return@withContext
        }
        // The share is already started on the server, only start it locally.
        addShare(runtime, roomId, room, beaconId = null, expiresAt = expiresAt)
    }

    /** The rooms in which the given session is sharing its live location from this device. */
    fun sharingRoomIds(sessionId: SessionId): StateFlow<Set<RoomId>> {
        return shares.mapState { it[sessionId]?.keys.orEmpty() }
    }

    suspend fun startShare(sessionId: SessionId, roomId: RoomId, duration: Duration): Result<Unit> = withContext(NonCancellable) {
        Timber.d("LiveLocationShareEngine starting share for $sessionId in $roomId with duration ${duration.inWholeSeconds}s")
        val runtime = getRuntime(sessionId).getOrElse { return@withContext Result.failure(it) }
        val room = runtime.client.getJoinedRoom(roomId)
            ?: return@withContext Result.failure(IllegalStateException("No room found for $roomId"))
        // Before starting a new location share, stop the current one if any is active.
        room.stopLiveLocationShare()
        dropShare(sessionId, roomId)
        room.startLiveLocationShare(duration.inWholeMilliseconds)
            .onSuccess { beaconId ->
                Timber.d("LiveLocationShareEngine wait remote echo of $beaconId")
                runtime.liveBeaconIds.first { beaconIds -> beaconId in beaconIds }
                val expiresAt = Instant.fromEpochMilliseconds(clock.epochMillis() + duration.inWholeMilliseconds)
                addShare(runtime, roomId, room, beaconId, expiresAt)
                // Send the last known location right away, so that the share does not wait for the next location update.
                lastKnownLocation.load()?.let { location ->
                    sendLocation(sessionId, roomId, location)
                }
            }
            .onFailure {
                Timber.e(it, "LiveLocationShareEngine failed to start share for $sessionId in $roomId")
                room.close()
            }
            .map { }
    }

    suspend fun stopShare(sessionId: SessionId, roomId: RoomId): Result<Unit> = withContext(NonCancellable) {
        Timber.d("LiveLocationShareEngine stopping share for $sessionId in $roomId")
        val share = shares.value[sessionId]?.get(roomId)
        val result = if (share != null) {
            share.room.stopLiveLocationShare()
        } else {
            // The share is not tracked locally, for instance because it has expired while the app was not running.
            stopRemoteShare(sessionId, roomId)
        }
        result
            .onSuccess {
                Timber.d("LiveLocationShareEngine share stopped successfully for $sessionId in $roomId")
            }
            .onFailure {
                Timber.e(it, "LiveLocationShareEngine failed to stop share for $sessionId in $roomId")
            }
            .also {
                dropShare(sessionId, roomId)
            }
    }

    /**
     * Called by [LiveLocationSharingService] when a new location is available.
     */
    suspend fun onLocationUpdate(location: Location) {
        val currentTimeMillis = clock.epochMillis()
        if (currentTimeMillis - lastDispatchMillis.load() < THROTTLE_WINDOW.inWholeMilliseconds) {
            Timber.d("Received location before $THROTTLE_WINDOW, ignore.")
            return
        }
        lastKnownLocation.store(location)
        lastDispatchMillis.store(currentTimeMillis)
        shares.value.forEach { (sessionId, sessionShares) ->
            sessionShares.forEach { (roomId, share) ->
                if (share.expiresAt.toEpochMilliseconds() <= currentTimeMillis) {
                    Timber.d("LiveLocationShareEngine location update detected expired share for $sessionId in $roomId, stopping")
                    stopShare(sessionId, roomId)
                } else {
                    sendLocation(sessionId, roomId, location)
                }
            }
        }
    }

    /**
     * Called by [LiveLocationSharingService] when the location cannot be provided anymore.
     */
    suspend fun onUnrecoverableError() {
        Timber.d("LiveLocationShareEngine unrecoverable error, stopping all shares")
        shares.value.forEach { (sessionId, sessionShares) ->
            sessionShares.keys.forEach { roomId ->
                stopShare(sessionId, roomId)
            }
        }
    }

    private suspend fun sendLocation(sessionId: SessionId, roomId: RoomId, location: Location) {
        val share = shares.value[sessionId]?.get(roomId) ?: return
        Timber.d("LiveLocationShareEngine sending location for $sessionId in $roomId")
        runCatchingExceptions {
            share.room.sendLiveLocation(location.toGeoUri()).getOrThrow()
        }.onFailure { error ->
            Timber.e(error, "LiveLocationShareEngine failed to send location for $sessionId in $roomId")
            if (error is LiveLocationException.NotLive) {
                dropShare(sessionId, roomId)
            }
        }
    }

    private suspend fun stopRemoteShare(sessionId: SessionId, roomId: RoomId): Result<Unit> {
        val client = matrixClientProvider.getOrRestore(sessionId).getOrElse { return Result.failure(it) }
        val room = client.getJoinedRoom(roomId) ?: return Result.failure(IllegalStateException("No room found for $roomId"))
        return try {
            room.stopLiveLocationShare()
        } finally {
            room.close()
        }
    }

    private suspend fun addShare(
        runtime: SessionRuntime,
        roomId: RoomId,
        room: JoinedRoom,
        beaconId: BeaconId?,
        expiresAt: Instant,
    ) {
        val sessionId = runtime.client.sessionId
        Timber.d("LiveLocationShareEngine share active for $sessionId in $roomId")
        val timeoutJob = runtime.scope.launch {
            delay(expiresAt.toEpochMilliseconds() - clock.epochMillis())
            stopShare(sessionId, roomId)
        }
        val share = ActiveShare(beaconId = beaconId, expiresAt = expiresAt, room = room, timeoutJob = timeoutJob)
        var previous: ActiveShare? = null
        shares.update { current ->
            val sessionShares = current[sessionId].orEmpty()
            previous = sessionShares[roomId]
            current + (sessionId to sessionShares + (roomId to share))
        }
        previous?.release()
        expiryStore.setExpiry(sessionId, roomId, expiresAt)
    }

    /**
     * Forget the share locally, without stopping it on the server.
     */
    private suspend fun dropShare(sessionId: SessionId, roomId: RoomId) {
        var removed: ActiveShare? = null
        shares.update { current ->
            val sessionShares = current[sessionId].orEmpty()
            removed = sessionShares[roomId]
            val updated = sessionShares - roomId
            if (updated.isEmpty()) current - sessionId else current + (sessionId to updated)
        }
        removed?.let {
            Timber.d("LiveLocationShareEngine drop local share for $sessionId in $roomId")
            it.release()
        }
        expiryStore.removeExpiry(sessionId, roomId)
    }

    /**
     * Forget everything about the session, which has been deleted. The shares cannot be stopped on the server anymore.
     */
    private suspend fun clearSession(sessionId: SessionId) = withContext(NonCancellable) {
        Timber.d("LiveLocationShareEngine clear state of $sessionId")
        runtimesMutex.withLock { runtimes.remove(sessionId) }?.scope?.cancel()
        var removed: Map<RoomId, ActiveShare>? = null
        shares.update { current ->
            removed = current[sessionId]
            current - sessionId
        }
        removed?.values?.forEach { it.release() }
        expiryStore.clear(sessionId)
    }

    private fun ActiveShare.release() {
        timeoutJob.cancel()
        room.close()
    }

    private suspend fun getRuntime(sessionId: SessionId): Result<SessionRuntime> = runtimesMutex.withLock {
        val client = matrixClientProvider.getOrRestore(sessionId).getOrElse { return@withLock Result.failure(it) }
        val existing = runtimes[sessionId]
        if (existing != null && existing.client === client && existing.isActive) {
            return@withLock Result.success(existing)
        }
        Timber.d("LiveLocationShareEngine creating runtime for $sessionId")
        val runtime = SessionRuntime(client)
        client.ownBeaconInfoUpdates
            .onEach { update -> onBeaconInfoUpdate(runtime, update) }
            .launchIn(runtime.scope)
        runtimes[sessionId] = runtime
        Result.success(runtime)
    }

    private suspend fun onBeaconInfoUpdate(runtime: SessionRuntime, update: BeaconInfoUpdate) {
        val sessionId = runtime.client.sessionId
        Timber.d("LiveLocationShareEngine received beaconInfoUpdate for $sessionId: $update")
        runtime.liveBeaconIds.update {
            if (update.isLive) it + update.beaconId else it - update.beaconId
        }
        val share = shares.value[sessionId]?.get(update.roomId) ?: return
        val isReplaced = update.isLive && share.beaconId != null && share.beaconId != update.beaconId
        val isStopped = !update.isLive && (share.beaconId == null || share.beaconId == update.beaconId)
        if (isReplaced || isStopped) {
            // The share has been stopped or replaced, for instance from another device.
            dropShare(sessionId, update.roomId)
        }
    }
}
