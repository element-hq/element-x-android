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
import io.element.android.features.location.impl.common.userlocation.hasLocationPermission
import io.element.android.features.location.impl.live.service.LiveLocationSharingService
import io.element.android.libraries.core.coroutine.DerivedStateFlow
import io.element.android.libraries.core.coroutine.mapState
import io.element.android.libraries.core.coroutine.withPreviousValue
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
import io.element.android.services.appnavstate.api.AppForegroundStateService
import io.element.android.services.toolbox.api.systemclock.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.atomics.AtomicLong
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

private val THROTTLE_WINDOW = 3.seconds
private val REMOTE_ECHO_TIMEOUT = 30.seconds
private const val ACTIVE_CLIENT_ATTEMPTS = 30
private val ACTIVE_CLIENT_RETRY_DELAY = 1.seconds
private const val USER_ACTION_ACTIVE_CLIENT_ATTEMPTS = 5
private val GET_ROOM_TIMEOUT = 30.seconds
private val RESTORE_RETRY_DELAY = 30.seconds

/** The session has been signed out, it will not get a new client. */
private class SessionUnavailableException(sessionId: SessionId) : IllegalStateException("Session $sessionId is not available anymore")

/**
 * Owns all the live location shares running on this device, for every session.
 *
 * It lives as long as the application, independently of the session displayed in the UI, so that switching account
 * does not affect the shares of the other accounts. The session-scoped [io.element.android.features.location.api.live.ActiveLiveLocationShareManager]
 * is a stateless view on this engine.
 *
 * It starts [LiveLocationSharingService] when the first share starts. The service stops itself once nothing is shared anymore:
 * stopping it from here could happen before it has called startForeground, which crashes the app.
 */
@OptIn(ExperimentalAtomicApi::class)
@SingleIn(AppScope::class)
@Suppress("LargeClass")
class LiveLocationShareEngine internal constructor(
    private val matrixClientProvider: MatrixClientProvider,
    private val expiryStore: LiveLocationExpiryStore,
    private val sessionStore: SessionStore,
    sessionObserver: SessionObserver,
    private val clock: SystemClock,
    private val appCoroutineScope: CoroutineScope,
    isInForeground: Flow<Boolean>,
    private val startService: () -> Unit,
    private val hasLocationPermission: () -> Boolean,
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
        appForegroundStateService: AppForegroundStateService,
    ) : this(
        matrixClientProvider = matrixClientProvider,
        expiryStore = expiryStore,
        sessionStore = sessionStore,
        sessionObserver = sessionObserver,
        clock = clock,
        appCoroutineScope = appCoroutineScope,
        isInForeground = appForegroundStateService.isInForeground,
        startService = {
            ContextCompat.startForegroundService(context, Intent(context, LiveLocationSharingService::class.java))
        },
        hasLocationPermission = { context.hasLocationPermission() },
    )

    /**
     * A live location share started on this device.
     * @param beaconId the id of the beacon, or null if the share has been restored from a version which did not persist it.
     * In this case it is set when the first live beacon of the room is received.
     * @param expiresAt the time at which the share ends.
     * @param runtime the runtime of the client the share is bound to.
     * @param room the room handle used to send the locations, closed when the share ends.
     * @param timeoutJob the job stopping the share when it expires.
     * @param isBeingReplaced true while a new share is being started in the same room. The share is kept until the new one
     * is active, so that the service keeps running, but it is not used anymore.
     */
    private data class ActiveShare(
        val beaconId: MutableStateFlow<BeaconId?>,
        val expiresAt: Instant,
        val runtime: SessionRuntime,
        val room: JoinedRoom,
        val timeoutJob: Job,
        val isBeingReplaced: Boolean = false,
    )

    /**
     * The resources used by the shares of a session. They are bound to the [MatrixClient] of the session,
     * so they are released when the client is closed.
     * [generation] is the generation of the session when the runtime has been created, see [sessionGenerations].
     */
    private class SessionRuntime(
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
     * A lock serializing the operations done on the share of a room, see [withRoomLock].
     * [users] is the number of coroutines holding or waiting for the lock, guarded by [roomLocks].
     */
    private class RoomLock {
        val mutex = Mutex()
        var users = 0
    }

    private val runtimesMutex = Mutex()
    private val runtimes = mutableMapOf<SessionId, SessionRuntime>()
    private val shares = MutableStateFlow<Map<SessionId, Map<RoomId, ActiveShare>>>(emptyMap())

    /**
     * Incremented each time a session is deleted. An operation started before the deletion of its session must not
     * add or persist a share once it completes.
     */
    private val sessionGenerations = ConcurrentHashMap<SessionId, Long>()

    /** Only contains the locks currently in use, guarded by itself. */
    private val roomLocks = mutableMapOf<Pair<SessionId, RoomId>, RoomLock>()

    /**
     * The shares whose restoration has failed and is being retried, see [scheduleRestore].
     * The value is the number of times a retry has been requested, so that a request received while a retry completes is not lost.
     */
    private val pendingRestores = MutableStateFlow<Map<Pair<SessionId, RoomId>, Int>>(emptyMap())

    private val restorationMutex = Mutex()

    /** The restoration of the shares done at startup, see [restore]. Guarded by [restorationMutex]. */
    private var restoration: Deferred<Boolean>? = null

    /** The job stopping all the shares because the location permission is missing, see [ensureServiceStarted]. */
    @Volatile
    private var missingPermissionJob: Job? = null

    private val lastDispatchMillis = AtomicLong(0L)
    private val lastKnownLocation = AtomicReference<Location?>(null)

    /**
     * True while at least one share is active on this device, for any session, or while the restoration of a share is retried.
     * In the latter case the share is still live on the server, so the service must keep running: it may not be allowed to start
     * again once the share is restored, for instance when the app is in background.
     */
    val isSharing: StateFlow<Boolean> = DerivedStateFlow(
        getValue = { hasShares(shares.value, pendingRestores.value) },
        flow = combine(shares, pendingRestores, ::hasShares),
    )

    private val sessionListener = object : SessionListener {
        override suspend fun onSessionDeleted(userId: String, wasLastSession: Boolean) {
            clearSession(SessionId(userId))
        }
    }

    init {
        sessionObserver.addListener(sessionListener)
        observeAvailableSessions()
        // The service is started when the first share is added, see [onSharingStarted]. It stops itself, see LiveLocationSharingService.
        isSharing
            .dropWhile { isSharing -> !isSharing }
            .filter { isSharing -> !isSharing }
            .onEach {
                Timber.d("LiveLocationShareEngine no more shares")
                lastKnownLocation.store(null)
            }
            .launchIn(appCoroutineScope)
        // The service is not allowed to start while the app is in background, for instance when the system restarts it after the
        // process has been killed. In this case the shares are kept, start the service again once the app is in foreground.
        // Starting the service while it is running has no effect.
        isInForeground
            .distinctUntilChanged()
            .filter { inForeground -> inForeground && isSharing.value }
            .onEach {
                Timber.d("LiveLocationShareEngine app in foreground, ensuring the service is started")
                ensureServiceStarted()
            }
            .catch { Timber.e(it, "LiveLocationShareEngine failed to observe the foreground state") }
            .launchIn(appCoroutineScope)
    }

    /**
     * Start the service when something starts being shared, i.e. [isSharing] becomes true.
     * This is not done by observing [isSharing]: it is conflated, so a brief false value may be missed if a share ends while
     * another one starts. Meanwhile the service may have seen this value and stopped itself, and the new share would not be
     * provided with location updates. Starting the service here, after the state has been updated, ensures that either the
     * start command is received after the service has stopped, or the service sees the new share before stopping.
     */
    private fun onSharingStarted() {
        Timber.d("LiveLocationShareEngine starting service")
        ensureServiceStarted()
    }

    /**
     * Start the service, or stop all the shares if the location permission is missing, for instance when the user has revoked it
     * while sharing. Without the permission, the service fails to enter the foreground and stops itself, which crashes the app
     * when it has been started with startForegroundService.
     * Stopping the shares can take some time: only stop them once at a time.
     */
    private fun ensureServiceStarted() {
        if (hasLocationPermission()) {
            runCatchingExceptions(startService).onFailure {
                Timber.e(it, "Failed to start live location sharing service")
            }
        } else {
            Timber.w("LiveLocationShareEngine location permission missing, stopping all shares")
            // This can be called concurrently, check and launch atomically so that the shares are only stopped once at a time.
            synchronized(this) {
                if (missingPermissionJob?.isActive == true) return
                missingPermissionJob = appCoroutineScope.launch { onUnrecoverableError() }
            }
        }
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
    private fun observeAvailableSessions() {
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
    private suspend fun restoreShare(sessionId: SessionId, roomId: RoomId) {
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
            val generation = generationOf(sessionId)
            if (shareToRestore(sessionId, roomId) == null) return@runCatchingExceptions RestoreResult.Done
            Timber.d("LiveLocationShareEngine restoring share for $sessionId in $roomId")
            val runtime = getRuntime(sessionId).getOrElse {
                Timber.e(it, "LiveLocationShareEngine failed to restore session $sessionId")
                return@runCatchingExceptions onRestoreFailure(sessionId, roomId, it)
            }
            val room = runtime.client.getJoinedRoomWithTimeout(roomId).getOrElse {
                Timber.e(it, "LiveLocationShareEngine failed to get room $roomId to restore the share of $sessionId")
                return@runCatchingExceptions onRestoreFailure(sessionId, roomId, it)
            }
            var isResumed = false
            val result = withRoomLock(sessionId, roomId) {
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
                            dropShare(sessionId, roomId)
                            RestoreResult.Done
                        }
                        persisted.isExpired() -> {
                            // The room cannot be retrieved from the active client, so the share cannot be stopped on the server.
                            // It has expired there too: do not retry forever.
                            Timber.w("LiveLocationShareEngine cannot stop expired share for $sessionId in $roomId, forget it")
                            dropShare(sessionId, roomId)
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
                        dropShare(sessionId, roomId)
                        RestoreResult.Done
                    }
                    else -> {
                        Timber.d("LiveLocationShareEngine resuming share for $sessionId in $roomId")
                        // The beacon was live when the share was persisted, after its start: a non live update received from now on
                        // means that it has been stopped, for instance from another device.
                        persisted.beaconId?.let { beaconId -> runtime.liveBeaconIds.update { it + beaconId } }
                        // The share is already started on the server, only start it locally.
                        addShare(runtime, generation, roomId, room, beaconId = persisted.beaconId, expiresAt = persisted.expiresAt)
                        isResumed = true
                        RestoreResult.Done
                    }
                }
            }
            if (isResumed) {
                // Send the last known location right away: with the minimum distance between updates, a user who does not move
                // may not receive a new location for a while.
                lastKnownLocation.load()?.let { location ->
                    sendLocation(sessionId, roomId, location)
                }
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
        return withRoomLock(sessionId, roomId) {
            val persisted = shareToRestore(sessionId, roomId) ?: return@withRoomLock RestoreResult.Done
            when {
                persisted.isExpired() -> {
                    // The share cannot be stopped on the server, it will expire there too.
                    Timber.w("LiveLocationShareEngine cannot stop expired share for $sessionId in $roomId, forget it")
                    dropShare(sessionId, roomId)
                    RestoreResult.Done
                }
                error is SessionUnavailableException -> {
                    // The session is signed out, the share can neither be resumed nor stopped on the server. Forget the local share,
                    // if any, and keep the persisted one: it is restored if the session becomes available again, stopped on a next
                    // start once expired, or cleared with the session.
                    forgetShare(sessionId, roomId)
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
     * While retrying, the service keeps running, see [isSharing].
     */
    private fun scheduleRestore(sessionId: SessionId, roomId: RoomId) {
        val key = sessionId to roomId
        var isAlreadyScheduled = false
        var wasSharing = false
        pendingRestores.update { pending ->
            isAlreadyScheduled = key in pending
            wasSharing = hasShares(shares.value, pending)
            pending + (key to (pending[key] ?: 0) + 1)
        }
        if (!wasSharing) onSharingStarted()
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
        pendingRestores.update { pending ->
            isRemoved = pending[key] == requests
            if (isRemoved) pending - key else pending
        }
        return isRemoved
    }

    /** The rooms in which the given session is sharing its live location from this device. */
    fun sharingRoomIds(sessionId: SessionId): StateFlow<Set<RoomId>> {
        return shares.mapState { it[sessionId]?.keys.orEmpty() }
    }

    suspend fun startShare(sessionId: SessionId, roomId: RoomId, duration: Duration): Result<Unit> = withContext(NonCancellable) {
        withRoomLock(sessionId, roomId) {
            startShareLocked(sessionId, roomId, duration)
        }.onSuccess {
            // Send the last known location right away, so that the share does not wait for the next location update.
            lastKnownLocation.load()?.let { location ->
                sendLocation(sessionId, roomId, location)
            }
        }
    }

    private suspend fun startShareLocked(sessionId: SessionId, roomId: RoomId, duration: Duration): Result<Unit> {
        Timber.d("LiveLocationShareEngine starting share for $sessionId in $roomId with duration ${duration.inWholeSeconds}s")
        val generation = generationOf(sessionId)
        // The user is waiting for the result, do not wait too long for a new client.
        val runtime = getRuntime(sessionId, USER_ACTION_ACTIVE_CLIENT_ATTEMPTS).getOrElse { return Result.failure(it) }
        val room = runtime.client.getJoinedRoomWithTimeout(roomId).getOrElse { return Result.failure(it) }
            ?: return Result.failure(IllegalStateException("No room found for $roomId"))
        // Keep the current share, if any, until the new one is active so that the service is not stopped meanwhile.
        val isReplacingShare = markShareAsBeingReplaced(sessionId, roomId)
        // Before starting a new location share, stop the current one if any is active.
        val stopCurrentResult = room.stopLiveLocationShare()
        // The share expires on the server relative to its start, not to the reception of its echo.
        val startMillis = clock.epochMillis()
        return room.startLiveLocationShare(duration.inWholeMilliseconds)
            .onSuccess { beaconId ->
                Timber.d("LiveLocationShareEngine wait remote echo of $beaconId")
                withTimeoutOrNull(REMOTE_ECHO_TIMEOUT) {
                    // Stop waiting if the client is closed, the echo will never be received.
                    combine(runtime.liveBeaconIds, runtime.isEnded) { beaconIds, isEnded -> isEnded || beaconId in beaconIds }
                        .first { it }
                } ?: Timber.w("LiveLocationShareEngine no remote echo of $beaconId after $REMOTE_ECHO_TIMEOUT")
                val expiresAt = Instant.fromEpochMilliseconds(startMillis + duration.inWholeMilliseconds)
                addShare(runtime, generation, roomId, room, beaconId, expiresAt)
            }
            .onFailure {
                Timber.e(it, "LiveLocationShareEngine failed to start share for $sessionId in $roomId")
                room.close()
                val isCurrentShareStillLive = stopCurrentResult.exceptionOrNull().isStillLive()
                when {
                    isReplacingShare && isCurrentShareStillLive -> {
                        // The current share could not be stopped, it may still be live on the server: keep it, so that it is still
                        // displayed and can be stopped by the user.
                        Timber.w("LiveLocationShareEngine current share for $sessionId in $roomId may still be live, keep it")
                        restoreReplacedShare(sessionId, roomId)
                    }
                    isCurrentShareStillLive -> {
                        // There is no local share, but a persisted one may be waiting to be restored and may still be live on
                        // the server: keep its persisted data so that it is still resumed or stopped.
                        Timber.w("LiveLocationShareEngine share for $sessionId in $roomId may still be live, keep its persisted data if any")
                    }
                    else -> dropShare(sessionId, roomId)
                }
            }
            .map { }
    }

    /**
     * Stop the share, as requested by the user. If it cannot be stopped on the server, it is kept so that the user can try again.
     */
    suspend fun stopShare(sessionId: SessionId, roomId: RoomId): Result<Unit> {
        return stopShare(sessionId, roomId, keepOnFailure = true)
    }

    private suspend fun stopShare(sessionId: SessionId, roomId: RoomId, keepOnFailure: Boolean): Result<Unit> = withContext(NonCancellable) {
        withRoomLock(sessionId, roomId) {
            // The user is waiting for the result, do not wait too long for a new client.
            stopShareLocked(sessionId, roomId, USER_ACTION_ACTIVE_CLIENT_ATTEMPTS, keepOnFailure)
        }
    }

    /**
     * Stop the share which expires at [expiresAt], if it has not been replaced meanwhile.
     */
    private suspend fun expireShare(sessionId: SessionId, roomId: RoomId, expiresAt: Instant) {
        withRoomLock(sessionId, roomId) {
            withContext(NonCancellable) {
                val share = shares.value[sessionId]?.get(roomId)?.takeIf { it.expiresAt == expiresAt && !it.isBeingReplaced }
                // A share whose client has been closed is being restored, which stops it if it has expired. Do not wait for a new
                // client while holding the lock of the room.
                if (share != null && share.runtime.isActive) {
                    Timber.d("LiveLocationShareEngine share expired for $sessionId in $roomId, stopping")
                    stopShareLocked(sessionId, roomId)
                }
            }
        }
    }

    /**
     * Must be called while holding the lock of the room, see [withRoomLock].
     * If keepOnFailure is true, the share is kept when it may still be live on the server, otherwise it is always forgotten.
     */
    private suspend fun stopShareLocked(
        sessionId: SessionId,
        roomId: RoomId,
        activeClientAttempts: Int = ACTIVE_CLIENT_ATTEMPTS,
        keepOnFailure: Boolean = false,
    ): Result<Unit> {
        Timber.d("LiveLocationShareEngine stopping share for $sessionId in $roomId")
        val share = shares.value[sessionId]?.get(roomId)
        val result = if (share != null && share.runtime.isActive) {
            share.room.stopLiveLocationShare()
        } else {
            // The share is not tracked locally, for instance because it has expired while the app was not running,
            // or its client has been closed.
            stopRemoteShare(sessionId, roomId, activeClientAttempts)
        }
        return result
            .onSuccess {
                Timber.d("LiveLocationShareEngine share stopped successfully for $sessionId in $roomId")
            }
            .onFailure {
                Timber.e(it, "LiveLocationShareEngine failed to stop share for $sessionId in $roomId")
            }
            .also { stopResult ->
                if (keepOnFailure && stopResult.exceptionOrNull().isStillLive()) {
                    Timber.w("LiveLocationShareEngine share for $sessionId in $roomId may still be live, keep it")
                } else {
                    dropShare(sessionId, roomId)
                }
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
                if (share.isBeingReplaced) {
                    return@forEach
                } else if (share.expiresAt.toEpochMilliseconds() <= currentTimeMillis) {
                    Timber.d("LiveLocationShareEngine location update detected expired share for $sessionId in $roomId")
                    // Do not wait for the lock of the room, it may be held for a while and the other shares must still
                    // receive the location.
                    appCoroutineScope.launch { expireShare(sessionId, roomId, share.expiresAt) }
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
        // The shares may not be restored yet, for instance when the service fails to start right after the app has been opened.
        // Wait for them, otherwise they would be resumed afterward while nothing can provide the location.
        restore()
        // Also stop the shares which are not running, but would be resumed later: the restorations being retried, and the shares
        // persisted for the available sessions. Stopping a share forgets it even if it cannot be stopped on the server, which ends
        // its restoration.
        val sharesToStop = buildSet {
            shares.value.forEach { (sessionId, sessionShares) ->
                sessionShares.keys.forEach { roomId -> add(sessionId to roomId) }
            }
            addAll(pendingRestores.value.keys)
            addAll(persistedSharesOfAvailableSessions())
        }
        coroutineScope {
            sharesToStop.forEach { (sessionId, roomId) ->
                launch { stopShare(sessionId, roomId, keepOnFailure = false) }
            }
        }
    }

    /**
     * The shares persisted for the sessions which are signed in. The shares of a signed out session are kept, they cannot be stopped
     * on the server until the session is available again.
     */
    private suspend fun persistedSharesOfAvailableSessions(): List<Pair<SessionId, RoomId>> {
        val sessions = runCatchingExceptions { sessionStore.getAllSessions() }.getOrElse {
            Timber.e(it, "LiveLocationShareEngine failed to get the sessions")
            return emptyList()
        }
        return sessions
            .filter { it.isTokenValid }
            .flatMap { sessionData ->
                val sessionId = SessionId(sessionData.userId)
                val roomIds = runCatchingExceptions { expiryStore.getShares(sessionId).keys }.getOrElse {
                    Timber.e(it, "LiveLocationShareEngine failed to get the shares of $sessionId")
                    emptySet()
                }
                roomIds.map { roomId -> sessionId to roomId }
            }
    }

    private suspend fun sendLocation(sessionId: SessionId, roomId: RoomId, location: Location) {
        val share = shares.value[sessionId]?.get(roomId) ?: return
        // A share whose client has been closed cannot send anything, it is being moved to the new client.
        if (share.isBeingReplaced || !share.runtime.isActive) return
        Timber.d("LiveLocationShareEngine sending location for $sessionId in $roomId")
        runCatchingExceptions {
            share.room.sendLiveLocation(location.toGeoUri()).getOrThrow()
        }.onFailure { error ->
            Timber.e(error, "LiveLocationShareEngine failed to send location for $sessionId in $roomId")
            if (error is LiveLocationException.NotLive) {
                dropShareIfCurrent(sessionId, roomId, share)
            }
        }
    }

    private suspend fun stopRemoteShare(sessionId: SessionId, roomId: RoomId, activeClientAttempts: Int): Result<Unit> {
        val client = getActiveClient(sessionId, activeClientAttempts).getOrElse { return Result.failure(it) }
        val room = client.getJoinedRoomWithTimeout(roomId).getOrElse { return Result.failure(it) }
            ?: return Result.failure(
                if (client.isRoomJoined(roomId)) IllegalStateException("No room found for $roomId") else RoomNotJoinedException(roomId)
            )
        return try {
            room.stopLiveLocationShare()
        } finally {
            room.close()
        }
    }

    /**
     * Start the share locally. Must be called while holding the lock of the room, see [withRoomLock].
     * [generation] is the generation of the session when the operation started. If the session has been deleted
     * meanwhile, the share is not added.
     */
    private suspend fun addShare(
        runtime: SessionRuntime,
        generation: Long,
        roomId: RoomId,
        room: JoinedRoom,
        beaconId: BeaconId?,
        expiresAt: Instant,
    ) {
        val sessionId = runtime.client.sessionId
        Timber.d("LiveLocationShareEngine share active for $sessionId in $roomId")
        val timeoutJob = launchTimeoutJob(runtime, roomId, expiresAt)
        val share = ActiveShare(
            beaconId = MutableStateFlow(beaconId),
            expiresAt = expiresAt,
            runtime = runtime,
            room = room,
            timeoutJob = timeoutJob,
        )
        var previous: ActiveShare? = null
        var wasSharing = false
        shares.update { current ->
            wasSharing = hasShares(current, pendingRestores.value)
            val sessionShares = current[sessionId].orEmpty()
            previous = sessionShares[roomId]
            current + (sessionId to sessionShares + (roomId to share))
        }
        previous?.release()
        // Check the state after adding the share: clearSession and the end of the runtime happen concurrently.
        when {
            generation != generationOf(sessionId) -> {
                Timber.w("LiveLocationShareEngine session $sessionId deleted while starting the share in $roomId, forget it")
                forgetShare(sessionId, roomId, expected = share)
            }
            !runtime.isActive -> {
                // The share may have been added after the shares of the runtime have been moved to the new client.
                // Restore it once the lock of the room is released, getting the new client may take a while.
                Timber.w("LiveLocationShareEngine client of $sessionId closed while starting the share in $roomId, restoring it")
                expiryStore.setExpiry(sessionId, roomId, expiresAt, beaconId).onFailure {
                    Timber.e(it, "LiveLocationShareEngine failed to persist the share for $sessionId in $roomId")
                }
                if (generation != generationOf(sessionId)) {
                    // The session has been deleted while persisting the share, the data of the session may have been cleared before.
                    Timber.w("LiveLocationShareEngine session $sessionId deleted while starting the share in $roomId, forget it")
                    forgetShare(sessionId, roomId, expected = share)
                    expiryStore.removeExpiry(sessionId, roomId)
                } else {
                    appCoroutineScope.launch { restoreShare(sessionId, roomId) }
                }
            }
            else -> {
                expiryStore.setExpiry(sessionId, roomId, expiresAt, beaconId).onFailure {
                    Timber.e(it, "LiveLocationShareEngine failed to persist the share for $sessionId in $roomId")
                }
                if (generation != generationOf(sessionId)) {
                    // The session has been deleted while persisting the share, the data of the session may have been cleared before.
                    Timber.w("LiveLocationShareEngine session $sessionId deleted while starting the share in $roomId, forget it")
                    forgetShare(sessionId, roomId, expected = share)
                    expiryStore.removeExpiry(sessionId, roomId)
                }
            }
        }
        // Start the service if this share has started the sharing. Check isSharing rather than this share: it may have been forgotten,
        // but another share added meanwhile did not start the service, as this share was present.
        if (!wasSharing && isSharing.value) onSharingStarted()
    }

    private fun launchTimeoutJob(runtime: SessionRuntime, roomId: RoomId, expiresAt: Instant): Job {
        return runtime.scope.launch {
            delay(expiresAt.toEpochMilliseconds() - clock.epochMillis())
            expireShare(runtime.client.sessionId, roomId, expiresAt)
        }
    }

    /**
     * Keep the current share of the room, if any, but stop using it while a new share is started.
     * Returns true if there is a current share.
     */
    private fun markShareAsBeingReplaced(sessionId: SessionId, roomId: RoomId): Boolean {
        var marked: ActiveShare? = null
        shares.update { current ->
            // The lambda may run several times, do not keep the value of a previous attempt.
            marked = null
            val sessionShares = current[sessionId].orEmpty()
            val share = sessionShares[roomId] ?: return@update current
            marked = share
            current + (sessionId to sessionShares + (roomId to share.copy(isBeingReplaced = true)))
        }
        marked?.timeoutJob?.cancel()
        return marked != null
    }

    /**
     * Use the share of the room again, the new share could not be started. Must be called while holding the lock of the room.
     */
    private fun restoreReplacedShare(sessionId: SessionId, roomId: RoomId) {
        val share = shares.value[sessionId]?.get(roomId)?.takeIf { it.isBeingReplaced } ?: return
        val restored = share.copy(isBeingReplaced = false, timeoutJob = launchTimeoutJob(share.runtime, roomId, share.expiresAt))
        var isRestored = false
        shares.update { current ->
            val sessionShares = current[sessionId].orEmpty()
            // The share may have been removed meanwhile, for instance if the session has been deleted.
            isRestored = sessionShares[roomId] === share
            if (isRestored) current + (sessionId to sessionShares + (roomId to restored)) else current
        }
        if (!isRestored) restored.timeoutJob.cancel()
    }

    /**
     * Whether a share may still be live on the server after failing to stop it with this error.
     */
    private fun Throwable?.isStillLive(): Boolean {
        return this != null && this !is LiveLocationException.NotLive && this !is RoomNotJoinedException
    }

    /**
     * Forget the share locally, only if it has not been replaced meanwhile.
     */
    private suspend fun dropShareIfCurrent(sessionId: SessionId, roomId: RoomId, share: ActiveShare) {
        withRoomLock(sessionId, roomId) {
            withContext(NonCancellable) {
                if (shares.value[sessionId]?.get(roomId) === share) {
                    dropShare(sessionId, roomId)
                }
            }
        }
    }

    /**
     * Forget the share locally, without stopping it on the server, and forget its persisted data.
     */
    private suspend fun dropShare(sessionId: SessionId, roomId: RoomId) {
        forgetShare(sessionId, roomId)
        expiryStore.removeExpiry(sessionId, roomId)
    }

    /**
     * Forget the share locally, but keep its persisted data so that it can be restored on the next start.
     * If [expected] is not null, the share is only forgotten if it is the current one.
     */
    private fun forgetShare(sessionId: SessionId, roomId: RoomId, expected: ActiveShare? = null) {
        var removed: ActiveShare? = null
        shares.update { current ->
            val sessionShares = current[sessionId].orEmpty()
            val share = sessionShares[roomId]
            if (share == null || expected != null && share !== expected) {
                removed = null
                return@update current
            }
            removed = share
            val updated = sessionShares - roomId
            if (updated.isEmpty()) current - sessionId else current + (sessionId to updated)
        }
        removed?.let {
            Timber.d("LiveLocationShareEngine drop local share for $sessionId in $roomId")
            it.release()
        }
    }

    /**
     * Forget everything about the session, which has been deleted. The shares cannot be stopped on the server anymore.
     */
    private suspend fun clearSession(sessionId: SessionId) = withContext(NonCancellable) {
        Timber.d("LiveLocationShareEngine clear state of $sessionId")
        // Increment the generation first, so that the operations in progress for this session do not add a share afterward,
        // and the shares of the runtime are not moved to a new client.
        sessionGenerations.merge(sessionId, 1L, Long::plus)
        var removed: Map<RoomId, ActiveShare>? = null
        shares.update { current ->
            removed = current[sessionId]
            current - sessionId
        }
        // Nothing can be restored for a deleted session: do not keep the service running for its pending restorations.
        pendingRestores.update { pending -> pending.filterKeys { (pendingSessionId, _) -> pendingSessionId != sessionId } }
        runtimesMutex.withLock { runtimes.remove(sessionId) }?.scope?.cancel()
        removed?.values?.forEach { it.release() }
        expiryStore.clear(sessionId)
    }

    private class RoomNotJoinedException(roomId: RoomId) : Exception("Room $roomId is not joined")

    private fun generationOf(sessionId: SessionId): Long = sessionGenerations[sessionId] ?: 0L

    private fun hasShares(shares: Map<SessionId, Map<RoomId, ActiveShare>>, pendingRestores: Map<Pair<SessionId, RoomId>, Int>): Boolean {
        return shares.isNotEmpty() || pendingRestores.isNotEmpty()
    }

    private fun ActiveShare.release() {
        timeoutJob.cancel()
        runCatchingExceptions { room.close() }.onFailure {
            Timber.e(it, "LiveLocationShareEngine failed to close room")
        }
    }

    /**
     * Serialize the operations done on the share of a room (start, stop, restore), so that they cannot interleave.
     */
    private suspend fun <T> withRoomLock(sessionId: SessionId, roomId: RoomId, block: suspend () -> T): T {
        val key = sessionId to roomId
        val lock = synchronized(roomLocks) {
            roomLocks.getOrPut(key) { RoomLock() }.also { it.users++ }
        }
        try {
            return lock.mutex.withLock { block() }
        } finally {
            synchronized(roomLocks) {
                lock.users--
                if (lock.users == 0) roomLocks.remove(key)
            }
        }
    }

    /**
     * Get the room, without waiting forever: if the room is not known yet, it waits for the room list to be loaded,
     * which may never happen, for instance when offline.
     */
    private suspend fun MatrixClient.getJoinedRoomWithTimeout(roomId: RoomId): Result<JoinedRoom?> {
        return withTimeoutOrNull(GET_ROOM_TIMEOUT) { runCatchingExceptions { getJoinedRoom(roomId) } }
            ?: Result.failure(IllegalStateException("Timeout while getting room $roomId"))
    }

    /**
     * Whether the room is joined according to the client. If it cannot be known, the room is considered joined.
     */
    private suspend fun MatrixClient.isRoomJoined(roomId: RoomId): Boolean {
        return getJoinedRoomIds().getOrNull()?.contains(roomId) ?: true
    }

    /**
     * Get the client of the session, waiting for a new one if the cached client has been closed, for instance after
     * its cache has been cleared.
     * Fails with [SessionUnavailableException] if the session is signed out, since no new client will be created.
     */
    private suspend fun getActiveClient(sessionId: SessionId, attempts: Int): Result<MatrixClient> {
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

    private suspend fun getRuntime(sessionId: SessionId, activeClientAttempts: Int = ACTIVE_CLIENT_ATTEMPTS): Result<SessionRuntime> {
        // Get the client outside of the lock, it may wait for a new client to be created.
        val client = getActiveClient(sessionId, activeClientAttempts).getOrElse { return Result.failure(it) }
        return runtimesMutex.withLock { getOrCreateRuntime(client) }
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
            appCoroutineScope.launch { onRuntimeEnded(runtime) }
        }
        runtimes[sessionId] = runtime
        return Result.success(runtime)
    }

    /**
     * The client of the runtime has been closed, for instance because its cache has been cleared.
     * Move the shares bound to it to the new client of the session.
     */
    private suspend fun onRuntimeEnded(runtime: SessionRuntime) {
        val sessionId = runtime.client.sessionId
        runtimesMutex.withLock {
            if (runtimes[sessionId] === runtime) runtimes.remove(sessionId)
        }
        // The session has been deleted, there is no new client to move the shares to.
        if (runtime.generation != generationOf(sessionId)) return
        val roomIds = shares.value[sessionId].orEmpty().filterValues { it.runtime === runtime }.keys
        if (roomIds.isEmpty()) return
        Timber.w("LiveLocationShareEngine client of $sessionId closed, moving ${roomIds.size} share(s) to the new client")
        coroutineScope {
            roomIds.forEach { roomId ->
                launch { restoreShare(sessionId, roomId) }
            }
        }
    }

    private suspend fun onBeaconInfoUpdate(runtime: SessionRuntime, update: BeaconInfoUpdate) {
        val sessionId = runtime.client.sessionId
        Timber.d("LiveLocationShareEngine received beaconInfoUpdate for $sessionId: $update")
        if (update.isLive) {
            runtime.liveBeaconIds.update { it + update.beaconId }
        }
        val share = shares.value[sessionId]?.get(update.roomId) ?: return
        // The updates of the share being replaced are expected, they are triggered by the replacement.
        if (share.isBeingReplaced) return
        val shareBeaconId = share.beaconId.value
        if (shareBeaconId == null) {
            // The share has been persisted by a version which did not store the beacon id. The first live beacon of the room is
            // its own one, delivered again by the sync. Until it is known, the stopped beacons cannot be matched with the share.
            if (update.isLive && share.beaconId.compareAndSet(null, update.beaconId)) {
                Timber.d("LiveLocationShareEngine beacon id of the share for $sessionId in ${update.roomId} is ${update.beaconId}")
                appCoroutineScope.launch { persistBeaconId(sessionId, update.roomId, share) }
            }
            return
        }
        val isReplaced = update.isLive && shareBeaconId != update.beaconId
        // Stopping a beacon sends a new beacon_info state event, so its id is not the id of the beacon. The updates only contain
        // the current state of the room, so a non live update received after the beacon has been seen live means it has been
        // stopped. Before, it may be the stop of the previous beacon, if the echo of the share has not been received.
        val isStopped = !update.isLive && shareBeaconId in runtime.liveBeaconIds.value
        if (isReplaced || isStopped) {
            // The share has been stopped or replaced, for instance from another device.
            // Do not block the collection of the updates while waiting for the lock of the room: a share being started
            // in this room holds it while waiting for the remote echo delivered by this collection.
            appCoroutineScope.launch { dropShareIfCurrent(sessionId, update.roomId, share) }
        }
    }

    private suspend fun persistBeaconId(sessionId: SessionId, roomId: RoomId, share: ActiveShare) {
        withRoomLock(sessionId, roomId) {
            withContext(NonCancellable) {
                // The share may have been copied meanwhile, for instance if its replacement has failed: the copies share the same
                // beacon id holder.
                if (shares.value[sessionId]?.get(roomId)?.beaconId === share.beaconId) {
                    expiryStore.setExpiry(sessionId, roomId, share.expiresAt, share.beaconId.value)
                }
            }
        }
    }
}
