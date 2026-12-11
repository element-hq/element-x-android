/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.location.impl.live

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.google.common.truth.Truth.assertThat
import io.element.android.features.location.api.Location
import io.element.android.libraries.matrix.api.MatrixClient
import io.element.android.libraries.matrix.api.core.EventId
import io.element.android.libraries.matrix.api.core.RoomId
import io.element.android.libraries.matrix.api.core.SessionId
import io.element.android.libraries.matrix.api.room.JoinedRoom
import io.element.android.libraries.matrix.api.room.location.BeaconInfoUpdate
import io.element.android.libraries.matrix.api.room.location.LiveLocationException
import io.element.android.libraries.matrix.test.AN_EVENT_ID
import io.element.android.libraries.matrix.test.AN_EVENT_ID_2
import io.element.android.libraries.matrix.test.AN_EVENT_ID_3
import io.element.android.libraries.matrix.test.A_ROOM_ID
import io.element.android.libraries.matrix.test.A_ROOM_ID_2
import io.element.android.libraries.matrix.test.A_SESSION_ID
import io.element.android.libraries.matrix.test.A_SESSION_ID_2
import io.element.android.libraries.matrix.test.FakeMatrixClient
import io.element.android.libraries.matrix.test.FakeMatrixClientProvider
import io.element.android.libraries.matrix.test.room.FakeJoinedRoom
import io.element.android.libraries.preferences.api.store.PreferenceDataStoreFactory
import io.element.android.libraries.sessionstorage.api.SessionData
import io.element.android.libraries.sessionstorage.api.SessionStore
import io.element.android.libraries.sessionstorage.test.InMemorySessionStore
import io.element.android.libraries.sessionstorage.test.aSessionData
import io.element.android.libraries.sessionstorage.test.observer.FakeSessionObserver
import io.element.android.services.toolbox.test.systemclock.FakeSystemClock
import io.element.android.tests.testutils.lambda.LambdaNoParamRecorder
import io.element.android.tests.testutils.lambda.LambdaOneParamRecorder
import io.element.android.tests.testutils.lambda.assert
import io.element.android.tests.testutils.lambda.lambdaRecorder
import io.element.android.tests.testutils.lambda.value
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.job
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class LiveLocationShareEngineTest {
    private val aLocation = Location(lat = 1.0, lon = 2.0, accuracy = 3f)

    @Test
    fun `starting a share waits for the beacon echo, persists the expiry and starts the service`() = runTest {
        val startService = lambdaRecorder<Unit> { }
        val stopService = lambdaRecorder<Unit> { }
        val session = aSession(A_SESSION_ID)
        val expiryStore = createInMemoryExpiryStore()
        val engine = createEngine(
            sessions = listOf(session),
            expiryStore = expiryStore,
            startService = startService,
            stopService = stopService,
        )

        val result = async { engine.startShare(A_SESSION_ID, A_ROOM_ID, 15.minutes) }
        runCurrent()
        assertThat(result.isCompleted).isFalse()
        session.emitLive(A_ROOM_ID)

        assertThat(result.await().isSuccess).isTrue()
        runCurrent()
        assertThat(engine.sharingRoomIds(A_SESSION_ID).value).containsExactly(A_ROOM_ID)
        assertThat(expiryStore.getExpiries(A_SESSION_ID)).containsKey(A_ROOM_ID)
        assert(startService).isCalledOnce()
        assert(stopService).isNeverCalled()
    }

    @Test
    fun `stopping the last share stops the service, removes the expiry and closes the room`() = runTest {
        val stopService = lambdaRecorder<Unit> { }
        val session = aSession(A_SESSION_ID)
        val expiryStore = createInMemoryExpiryStore()
        val engine = createEngine(sessions = listOf(session), expiryStore = expiryStore, stopService = stopService)
        startAndEcho(engine, session, A_ROOM_ID)

        val result = engine.stopShare(A_SESSION_ID, A_ROOM_ID)
        runCurrent()

        assertThat(result.isSuccess).isTrue()
        assertThat(engine.sharingRoomIds(A_SESSION_ID).value).isEmpty()
        assertThat(expiryStore.getExpiries(A_SESSION_ID)).isEmpty()
        assert(stopService).isCalledOnce()
        session.rooms.getValue(A_ROOM_ID).baseRoom.assertDestroyed()
    }

    @Test
    fun `two sessions can share at the same time and receive the same locations`() = runTest {
        val startService = lambdaRecorder<Unit> { }
        val stopService = lambdaRecorder<Unit> { }
        val sessionA = aSession(A_SESSION_ID)
        val sessionB = aSession(A_SESSION_ID_2)
        val engine = createEngine(
            sessions = listOf(sessionA, sessionB),
            startService = startService,
            stopService = stopService,
        )
        startAndEcho(engine, sessionA, A_ROOM_ID)
        startAndEcho(engine, sessionB, A_ROOM_ID)

        assertThat(engine.sharingRoomIds(A_SESSION_ID).value).containsExactly(A_ROOM_ID)
        assertThat(engine.sharingRoomIds(A_SESSION_ID_2).value).containsExactly(A_ROOM_ID)
        assert(startService).isCalledOnce()

        engine.onLocationUpdate(aLocation)
        assert(sessionA.sendLiveLocation).isCalledOnce().with(value(aLocation.toGeoUri()))
        assert(sessionB.sendLiveLocation).isCalledOnce().with(value(aLocation.toGeoUri()))

        engine.stopShare(A_SESSION_ID, A_ROOM_ID)
        runCurrent()
        assertThat(engine.sharingRoomIds(A_SESSION_ID).value).isEmpty()
        assertThat(engine.sharingRoomIds(A_SESSION_ID_2).value).containsExactly(A_ROOM_ID)
        assert(stopService).isNeverCalled()

        engine.stopShare(A_SESSION_ID_2, A_ROOM_ID)
        runCurrent()
        assert(stopService).isCalledOnce()
    }

    @Test
    fun `the service is started when sharing starts, without relying on the observers of isSharing`() = runTest {
        val startService = lambdaRecorder<Unit> { }
        val session = aSession(A_SESSION_ID, roomIds = listOf(A_ROOM_ID, A_ROOM_ID_2))
        // The observers of isSharing never run: they may miss a brief false value, while the service has seen it and stopped itself.
        val idleScope = CoroutineScope(StandardTestDispatcher(TestCoroutineScheduler()))
        val engine = createEngine(sessions = listOf(session), startService = startService, appCoroutineScope = idleScope)

        startAndEcho(engine, session, A_ROOM_ID)
        assert(startService).isCalledOnce()

        // A share added while sharing does not start the service again.
        startAndEcho(engine, session, A_ROOM_ID_2)
        assert(startService).isCalledOnce()

        engine.stopShare(A_SESSION_ID, A_ROOM_ID)
        engine.stopShare(A_SESSION_ID, A_ROOM_ID_2)
        runCurrent()
        assertThat(engine.isSharing.value).isFalse()

        startAndEcho(engine, session, A_ROOM_ID)
        assert(startService).isCalledExactly(2)
        idleScope.cancel()
    }

    @Test
    fun `stopping a share does not affect the other shares of the session`() = runTest {
        val session = aSession(A_SESSION_ID, roomIds = listOf(A_ROOM_ID, A_ROOM_ID_2))
        val engine = createEngine(sessions = listOf(session))
        startAndEcho(engine, session, A_ROOM_ID)
        startAndEcho(engine, session, A_ROOM_ID_2)

        engine.stopShare(A_SESSION_ID, A_ROOM_ID)
        // The non live echo of the stopped beacon must not stop the other share.
        session.beaconInfoUpdates.emit(BeaconInfoUpdate(roomId = A_ROOM_ID, beaconId = AN_EVENT_ID, isLive = false))
        runCurrent()

        assertThat(engine.sharingRoomIds(A_SESSION_ID).value).containsExactly(A_ROOM_ID_2)
    }

    @Test
    fun `a share stopped from another device is dropped locally`() = runTest {
        val stopService = lambdaRecorder<Unit> { }
        val session = aSession(A_SESSION_ID)
        val expiryStore = createInMemoryExpiryStore()
        val engine = createEngine(sessions = listOf(session), expiryStore = expiryStore, stopService = stopService)
        startAndEcho(engine, session, A_ROOM_ID)

        // Stopping the beacon sends a new beacon_info state event, with its own id.
        session.beaconInfoUpdates.emit(BeaconInfoUpdate(roomId = A_ROOM_ID, beaconId = AN_EVENT_ID_2, isLive = false))
        runCurrent()

        assertThat(engine.sharingRoomIds(A_SESSION_ID).value).isEmpty()
        assertThat(expiryStore.getExpiries(A_SESSION_ID)).isEmpty()
        assert(stopService).isCalledOnce()
    }

    @Test
    fun `a non live update received before the beacon has been seen live does not drop the share`() = runTest {
        val session = aSession(A_SESSION_ID)
        val engine = createEngine(sessions = listOf(session))

        // The echo of the beacon is not received in time, the share is started anyway.
        val result = async { engine.startShare(A_SESSION_ID, A_ROOM_ID, 15.minutes) }
        advanceTimeBy(31.seconds)
        assertThat(result.await().isSuccess).isTrue()

        // It may be the stop of the previous beacon, delivered late.
        session.beaconInfoUpdates.emit(BeaconInfoUpdate(roomId = A_ROOM_ID, beaconId = AN_EVENT_ID_2, isLive = false))
        runCurrent()
        assertThat(engine.sharingRoomIds(A_SESSION_ID).value).containsExactly(A_ROOM_ID)

        // Once the beacon has been seen live, a non live update means it has been stopped.
        session.emitLive(A_ROOM_ID)
        runCurrent()
        session.beaconInfoUpdates.emit(BeaconInfoUpdate(roomId = A_ROOM_ID, beaconId = AN_EVENT_ID_3, isLive = false))
        runCurrent()
        assertThat(engine.sharingRoomIds(A_SESSION_ID).value).isEmpty()
    }

    @Test
    fun `a new live beacon from another device drops the share locally`() = runTest {
        val session = aSession(A_SESSION_ID)
        val engine = createEngine(sessions = listOf(session))
        startAndEcho(engine, session, A_ROOM_ID)

        session.beaconInfoUpdates.emit(BeaconInfoUpdate(roomId = A_ROOM_ID, beaconId = AN_EVENT_ID_2, isLive = true))
        runCurrent()
        assertThat(engine.sharingRoomIds(A_SESSION_ID).value).isEmpty()
    }

    @Test
    fun `share is stopped when its timeout elapses`() = runTest {
        val session = aSession(A_SESSION_ID)
        val expiryStore = createInMemoryExpiryStore()
        val engine = createEngine(sessions = listOf(session), expiryStore = expiryStore)
        startAndEcho(engine, session, A_ROOM_ID, duration = 1.minutes)
        assert(session.stopLiveLocationShare).isCalledOnce()

        advanceTimeBy(1.minutes + 1.minutes)

        assertThat(engine.sharingRoomIds(A_SESSION_ID).value).isEmpty()
        assertThat(expiryStore.getExpiries(A_SESSION_ID)).isEmpty()
        assert(session.stopLiveLocationShare).isCalledExactly(2)
    }

    @Test
    fun `location update after expiry stops the share and does not send the location`() = runTest {
        val clock = FakeSystemClock(epochMillisResult = 10_000L)
        val session = aSession(A_SESSION_ID)
        val engine = createEngine(sessions = listOf(session), clock = clock)
        startAndEcho(engine, session, A_ROOM_ID, duration = 1.minutes)

        clock.epochMillisResult += 1.minutes.inWholeMilliseconds + 1_000L
        engine.onLocationUpdate(aLocation)
        // The share is stopped asynchronously.
        advanceTimeBy(1.seconds)

        assertThat(engine.sharingRoomIds(A_SESSION_ID).value).isEmpty()
        assert(session.sendLiveLocation).isNeverCalled()
        // Once defensively when starting, once when the expiry is detected.
        assert(session.stopLiveLocationShare).isCalledExactly(2)
    }

    @Test
    fun `sending a location to a beacon which is not live anymore drops the share`() = runTest {
        val session = aSession(A_SESSION_ID, sendLiveLocationResult = Result.failure(LiveLocationException.NotLive()))
        val engine = createEngine(sessions = listOf(session))
        startAndEcho(engine, session, A_ROOM_ID)

        engine.onLocationUpdate(aLocation)

        assertThat(engine.sharingRoomIds(A_SESSION_ID).value).isEmpty()
    }

    @Test
    fun `unrecoverable error stops the shares of every session`() = runTest {
        val sessionA = aSession(A_SESSION_ID)
        val sessionB = aSession(A_SESSION_ID_2)
        val engine = createEngine(sessions = listOf(sessionA, sessionB))
        startAndEcho(engine, sessionA, A_ROOM_ID)
        startAndEcho(engine, sessionB, A_ROOM_ID)

        engine.onUnrecoverableError()

        assertThat(engine.isSharing.value).isFalse()
        assert(sessionA.stopLiveLocationShare).isCalledExactly(2)
        assert(sessionB.stopLiveLocationShare).isCalledExactly(2)
    }

    @Test
    fun `unrecoverable error before the restoration stops the persisted shares`() = runTest {
        val session = aSession(A_SESSION_ID)
        val expiryStore = createInMemoryExpiryStore().apply {
            setExpiry(A_SESSION_ID, A_ROOM_ID, Instant.fromEpochMilliseconds(70_000L))
        }
        val engine = createEngine(
            sessions = listOf(session),
            expiryStore = expiryStore,
            clock = FakeSystemClock(epochMillisResult = 10_000L),
        )

        // For instance, the service restarted by the system fails to start before anything has been restored.
        engine.onUnrecoverableError()
        engine.restore()
        runCurrent()

        assertThat(engine.isSharing.value).isFalse()
        assertThat(expiryStore.getExpiries(A_SESSION_ID)).isEmpty()
        assert(session.stopLiveLocationShare).isCalledOnce()
    }

    @Test
    fun `the service is not started and the shares are stopped when the location permission is missing`() = runTest {
        val startService = lambdaRecorder<Unit> { }
        val session = aSession(A_SESSION_ID)
        val expiryStore = createInMemoryExpiryStore()
        val engine = createEngine(
            sessions = listOf(session),
            expiryStore = expiryStore,
            startService = startService,
            hasLocationPermission = { false },
        )

        startAndEcho(engine, session, A_ROOM_ID)
        advanceTimeBy(1.minutes)
        runCurrent()

        assert(startService).isNeverCalled()
        assertThat(engine.isSharing.value).isFalse()
        assertThat(expiryStore.getExpiries(A_SESSION_ID)).isEmpty()
        // Called before starting the share, then to stop it.
        assert(session.stopLiveLocationShare).isCalledExactly(2)
    }

    @Test
    fun `the shares are stopped when the app comes to foreground after the location permission has been revoked`() = runTest {
        val startService = lambdaRecorder<Unit> { }
        val isInForeground = MutableStateFlow(false)
        var hasLocationPermission = true
        val session = aSession(A_SESSION_ID)
        val engine = createEngine(
            sessions = listOf(session),
            startService = startService,
            isInForeground = isInForeground,
            hasLocationPermission = { hasLocationPermission },
        )
        startAndEcho(engine, session, A_ROOM_ID)
        assert(startService).isCalledOnce()

        hasLocationPermission = false
        isInForeground.value = true
        advanceTimeBy(1.minutes)
        runCurrent()

        assert(startService).isCalledOnce()
        assertThat(engine.isSharing.value).isFalse()
        assert(session.stopLiveLocationShare).isCalledExactly(2)
    }

    @Test
    fun `the service is started again when the app comes to foreground while sharing`() = runTest {
        val startService = lambdaRecorder<Unit> { }
        val isInForeground = MutableStateFlow(false)
        val session = aSession(A_SESSION_ID)
        val engine = createEngine(sessions = listOf(session), startService = startService, isInForeground = isInForeground)
        runCurrent()

        // Nothing is shared, the service is not started.
        isInForeground.value = true
        runCurrent()
        assert(startService).isNeverCalled()

        isInForeground.value = false
        startAndEcho(engine, session, A_ROOM_ID)
        assert(startService).isCalledOnce()

        // The service may have failed to start in background, it is started again once the app is in foreground.
        isInForeground.value = true
        runCurrent()
        assert(startService).isCalledExactly(2)
        assertThat(engine.sharingRoomIds(A_SESSION_ID).value).containsExactly(A_ROOM_ID)
        // Only called before starting the share.
        assert(session.stopLiveLocationShare).isCalledOnce()
    }

    @Test
    fun `location updates inside the throttle window are dropped`() = runTest {
        val clock = FakeSystemClock(epochMillisResult = 10_000L)
        val session = aSession(A_SESSION_ID)
        val engine = createEngine(sessions = listOf(session), clock = clock)
        startAndEcho(engine, session, A_ROOM_ID)
        val secondLocation = Location(lat = 4.0, lon = 5.0, accuracy = 6f)
        val thirdLocation = Location(lat = 7.0, lon = 8.0, accuracy = 9f)

        engine.onLocationUpdate(aLocation)
        clock.epochMillisResult += 500
        engine.onLocationUpdate(secondLocation)
        clock.epochMillisResult += 3_000
        engine.onLocationUpdate(thirdLocation)

        assert(session.sendLiveLocation).isCalledExactly(2).withSequence(
            listOf(value(aLocation.toGeoUri())),
            listOf(value(thirdLocation.toGeoUri())),
        )
    }

    @Test
    fun `a new share receives the last known location right away`() = runTest {
        val session = aSession(A_SESSION_ID, roomIds = listOf(A_ROOM_ID, A_ROOM_ID_2))
        val engine = createEngine(sessions = listOf(session))
        startAndEcho(engine, session, A_ROOM_ID)
        engine.onLocationUpdate(aLocation)

        startAndEcho(engine, session, A_ROOM_ID_2)

        assert(session.sendLiveLocation).isCalledExactly(2)
    }

    @Test
    fun `stopping a share which is not tracked stops it on the server and closes the room`() = runTest {
        val session = aSession(A_SESSION_ID)
        val engine = createEngine(sessions = listOf(session))

        val result = engine.stopShare(A_SESSION_ID, A_ROOM_ID)

        assertThat(result.isSuccess).isTrue()
        assert(session.stopLiveLocationShare).isCalledOnce()
        session.rooms.getValue(A_ROOM_ID).baseRoom.assertDestroyed()
    }

    @Test
    fun `starting a share fails if the session cannot be restored`() = runTest {
        val engine = createEngine(sessions = emptyList())

        val result = engine.startShare(A_SESSION_ID, A_ROOM_ID, 15.minutes)

        assertThat(result.isFailure).isTrue()
        assertThat(engine.isSharing.value).isFalse()
    }

    @Test
    fun `restore resumes the unexpired shares of every session without starting them again`() = runTest {
        val startService = lambdaRecorder<Unit> { }
        val sessionA = aSession(A_SESSION_ID)
        val sessionB = aSession(A_SESSION_ID_2)
        val expiryStore = createInMemoryExpiryStore().apply {
            setExpiry(A_SESSION_ID, A_ROOM_ID, Instant.fromEpochMilliseconds(70_000L))
            setExpiry(A_SESSION_ID_2, A_ROOM_ID, Instant.fromEpochMilliseconds(70_000L))
        }
        val engine = createEngine(
            sessions = listOf(sessionA, sessionB),
            expiryStore = expiryStore,
            clock = FakeSystemClock(epochMillisResult = 10_000L),
            startService = startService,
        )

        engine.restore()
        runCurrent()

        assertThat(engine.sharingRoomIds(A_SESSION_ID).value).containsExactly(A_ROOM_ID)
        assertThat(engine.sharingRoomIds(A_SESSION_ID_2).value).containsExactly(A_ROOM_ID)
        assert(startService).isCalledOnce()
        assert(sessionA.stopLiveLocationShare).isNeverCalled()

        engine.onLocationUpdate(aLocation)
        assert(sessionA.sendLiveLocation).isCalledOnce()
        assert(sessionB.sendLiveLocation).isCalledOnce()

        // The remaining duration is 1 minute.
        advanceTimeBy(1.minutes + 1.minutes)
        assertThat(engine.isSharing.value).isFalse()
        assert(sessionA.stopLiveLocationShare).isCalledOnce()
    }

    @Test
    fun `restore stops the expired shares on the server and forgets them`() = runTest {
        val startService = lambdaRecorder<Unit> { }
        val session = aSession(A_SESSION_ID)
        val expiryStore = createInMemoryExpiryStore().apply {
            setExpiry(A_SESSION_ID, A_ROOM_ID, Instant.fromEpochMilliseconds(1_000L))
        }
        val engine = createEngine(
            sessions = listOf(session),
            expiryStore = expiryStore,
            clock = FakeSystemClock(epochMillisResult = 10_000L),
            startService = startService,
        )

        engine.restore()
        runCurrent()

        assertThat(engine.isSharing.value).isFalse()
        assertThat(expiryStore.getExpiries(A_SESSION_ID)).isEmpty()
        assert(session.stopLiveLocationShare).isCalledOnce()
        assert(startService).isNeverCalled()
    }

    @Test
    fun `restore is only done once`() = runTest {
        val session = aSession(A_SESSION_ID)
        val expiryStore = createInMemoryExpiryStore().apply {
            setExpiry(A_SESSION_ID, A_ROOM_ID, Instant.fromEpochMilliseconds(1_000L))
        }
        val engine = createEngine(sessions = listOf(session), expiryStore = expiryStore)

        engine.restore()
        expiryStore.setExpiry(A_SESSION_ID, A_ROOM_ID, Instant.fromEpochMilliseconds(1_000L))
        engine.restore()

        assert(session.stopLiveLocationShare).isCalledOnce()
    }

    @Test
    fun `restore does not replace a share started before`() = runTest {
        val session = aSession(A_SESSION_ID)
        val expiryStore = createInMemoryExpiryStore()
        val engine = createEngine(sessions = listOf(session), expiryStore = expiryStore)
        startAndEcho(engine, session, A_ROOM_ID)

        engine.restore()
        // If the share had been replaced by a restored one, its beacon id would be unknown and this beacon would be adopted.
        session.beaconInfoUpdates.emit(BeaconInfoUpdate(roomId = A_ROOM_ID, beaconId = AN_EVENT_ID_2, isLive = true))
        runCurrent()

        assertThat(engine.sharingRoomIds(A_SESSION_ID).value).isEmpty()
    }

    @Test
    fun `deleting a session clears its shares only`() = runTest {
        val stopService = lambdaRecorder<Unit> { }
        val sessionObserver = FakeSessionObserver()
        val sessionA = aSession(A_SESSION_ID)
        val sessionB = aSession(A_SESSION_ID_2)
        val expiryStore = createInMemoryExpiryStore()
        val engine = createEngine(
            sessions = listOf(sessionA, sessionB),
            expiryStore = expiryStore,
            sessionObserver = sessionObserver,
            stopService = stopService,
        )
        startAndEcho(engine, sessionA, A_ROOM_ID)
        startAndEcho(engine, sessionB, A_ROOM_ID)

        sessionObserver.onSessionDeleted(A_SESSION_ID.value, wasLastSession = false)
        runCurrent()

        assertThat(engine.sharingRoomIds(A_SESSION_ID).value).isEmpty()
        assertThat(engine.sharingRoomIds(A_SESSION_ID_2).value).containsExactly(A_ROOM_ID)
        assertThat(expiryStore.getExpiries(A_SESSION_ID)).isEmpty()
        assertThat(expiryStore.getExpiries(A_SESSION_ID_2)).containsKey(A_ROOM_ID)
        // The share cannot be stopped on the server, the session is gone.
        assert(sessionA.stopLiveLocationShare).isCalledOnce()
        sessionA.rooms.getValue(A_ROOM_ID).baseRoom.assertDestroyed()
        assert(stopService).isNeverCalled()

        sessionObserver.onSessionDeleted(A_SESSION_ID_2.value, wasLastSession = true)
        runCurrent()
        assertThat(engine.isSharing.value).isFalse()
        assert(stopService).isCalledOnce()
    }

    @Test
    fun `a session can share again after it has been deleted and created again`() = runTest {
        val sessionObserver = FakeSessionObserver()
        val session = aSession(A_SESSION_ID)
        val engine = createEngine(sessions = listOf(session), sessionObserver = sessionObserver)
        startAndEcho(engine, session, A_ROOM_ID)
        sessionObserver.onSessionDeleted(A_SESSION_ID.value)
        runCurrent()

        startAndEcho(engine, session, A_ROOM_ID)

        assertThat(engine.sharingRoomIds(A_SESSION_ID).value).containsExactly(A_ROOM_ID)
    }

    @Test
    fun `starting a new share in the same room keeps the service running`() = runTest {
        val startService = lambdaRecorder<Unit> { }
        val stopService = lambdaRecorder<Unit> { }
        val session = aSession(A_SESSION_ID)
        val engine = createEngine(sessions = listOf(session), startService = startService, stopService = stopService)
        startAndEcho(engine, session, A_ROOM_ID)

        startAndEcho(engine, session, A_ROOM_ID)

        assertThat(engine.sharingRoomIds(A_SESSION_ID).value).containsExactly(A_ROOM_ID)
        assert(startService).isCalledOnce()
        assert(stopService).isNeverCalled()
    }

    @Test
    fun `a share which cannot be stopped by the user is kept so that the user can try again`() = runTest {
        var stopResult = Result.failure<Unit>(LiveLocationException.Network())
        val session = aSession(A_SESSION_ID, stopLiveLocationShareResult = { stopResult })
        val expiryStore = createInMemoryExpiryStore()
        val engine = createEngine(sessions = listOf(session), expiryStore = expiryStore)
        startAndEcho(engine, session, A_ROOM_ID)

        assertThat(engine.stopShare(A_SESSION_ID, A_ROOM_ID).isFailure).isTrue()
        runCurrent()
        assertThat(engine.sharingRoomIds(A_SESSION_ID).value).containsExactly(A_ROOM_ID)
        assertThat(expiryStore.getExpiries(A_SESSION_ID)).containsKey(A_ROOM_ID)

        stopResult = Result.success(Unit)
        assertThat(engine.stopShare(A_SESSION_ID, A_ROOM_ID).isSuccess).isTrue()
        runCurrent()
        assertThat(engine.sharingRoomIds(A_SESSION_ID).value).isEmpty()
        assertThat(expiryStore.getExpiries(A_SESSION_ID)).isEmpty()
    }

    @Test
    fun `a share which is not live anymore is forgotten when the user fails to stop it`() = runTest {
        val session = aSession(A_SESSION_ID, stopLiveLocationShareResult = { Result.failure(LiveLocationException.NotLive()) })
        val expiryStore = createInMemoryExpiryStore()
        val engine = createEngine(sessions = listOf(session), expiryStore = expiryStore)
        startAndEcho(engine, session, A_ROOM_ID)

        assertThat(engine.stopShare(A_SESSION_ID, A_ROOM_ID).isFailure).isTrue()
        runCurrent()

        assertThat(engine.sharingRoomIds(A_SESSION_ID).value).isEmpty()
        assertThat(expiryStore.getExpiries(A_SESSION_ID)).isEmpty()
    }

    @Test
    fun `the current share is kept if it cannot be stopped and the new share cannot be started`() = runTest {
        var stopResult = Result.success(Unit)
        var startResult = Result.success(AN_EVENT_ID)
        val session = aSession(
            sessionId = A_SESSION_ID,
            stopLiveLocationShareResult = { stopResult },
            startLiveLocationShareResult = { startResult },
        )
        val expiryStore = createInMemoryExpiryStore()
        val engine = createEngine(sessions = listOf(session), expiryStore = expiryStore)
        startAndEcho(engine, session, A_ROOM_ID)

        stopResult = Result.failure(LiveLocationException.Network())
        startResult = Result.failure(LiveLocationException.Network())
        assertThat(engine.startShare(A_SESSION_ID, A_ROOM_ID, 30.minutes).isFailure).isTrue()
        runCurrent()

        assertThat(engine.sharingRoomIds(A_SESSION_ID).value).containsExactly(A_ROOM_ID)
        assertThat(expiryStore.getExpiries(A_SESSION_ID)).containsKey(A_ROOM_ID)
        engine.onLocationUpdate(aLocation)
        assert(session.sendLiveLocation).isCalledOnce()

        // The share still expires.
        advanceTimeBy(15.minutes)
        runCurrent()
        assertThat(engine.sharingRoomIds(A_SESSION_ID).value).isEmpty()
        assertThat(expiryStore.getExpiries(A_SESSION_ID)).isEmpty()
    }

    @Test
    fun `a persisted share is kept if it cannot be stopped and the new share cannot be started`() = runTest {
        val session = aSession(
            sessionId = A_SESSION_ID,
            stopLiveLocationShareResult = { Result.failure(LiveLocationException.Network()) },
            startLiveLocationShareResult = { Result.failure(LiveLocationException.Network()) },
        )
        val expiryStore = createInMemoryExpiryStore()
        // The share is persisted, but not restored yet, so there is no local share.
        expiryStore.setExpiry(A_SESSION_ID, A_ROOM_ID, Instant.fromEpochMilliseconds(15.minutes.inWholeMilliseconds))
        val engine = createEngine(sessions = listOf(session), expiryStore = expiryStore)

        assertThat(engine.startShare(A_SESSION_ID, A_ROOM_ID, 30.minutes).isFailure).isTrue()
        runCurrent()

        assertThat(engine.sharingRoomIds(A_SESSION_ID).value).isEmpty()
        assertThat(expiryStore.getExpiries(A_SESSION_ID)).containsKey(A_ROOM_ID)
    }

    @Test
    fun `the current share is forgotten if it has been stopped and the new share cannot be started`() = runTest {
        var startResult = Result.success(AN_EVENT_ID)
        val session = aSession(A_SESSION_ID, startLiveLocationShareResult = { startResult })
        val expiryStore = createInMemoryExpiryStore()
        val engine = createEngine(sessions = listOf(session), expiryStore = expiryStore)
        startAndEcho(engine, session, A_ROOM_ID)

        startResult = Result.failure(LiveLocationException.Network())
        assertThat(engine.startShare(A_SESSION_ID, A_ROOM_ID, 30.minutes).isFailure).isTrue()
        runCurrent()

        assertThat(engine.sharingRoomIds(A_SESSION_ID).value).isEmpty()
        assertThat(expiryStore.getExpiries(A_SESSION_ID)).isEmpty()
    }

    @Test
    fun `the beacon id of a share is persisted and used to detect a replacement after a restore`() = runTest {
        val session = aSession(A_SESSION_ID)
        val expiryStore = createInMemoryExpiryStore()
        createEngine(sessions = listOf(session), expiryStore = expiryStore).let { engine ->
            startAndEcho(engine, session, A_ROOM_ID)
        }
        assertThat(expiryStore.getShares(A_SESSION_ID).getValue(A_ROOM_ID).beaconId).isEqualTo(AN_EVENT_ID)

        // The process is restarted.
        val restoredSession = aSession(A_SESSION_ID)
        val engine = createEngine(sessions = listOf(restoredSession), expiryStore = expiryStore)
        engine.restore()
        runCurrent()
        // An update of the restored beacon does not affect the share.
        restoredSession.emitLive(A_ROOM_ID)
        runCurrent()
        assertThat(engine.sharingRoomIds(A_SESSION_ID).value).containsExactly(A_ROOM_ID)

        // Another device starts a new beacon in the room.
        restoredSession.beaconInfoUpdates.emit(BeaconInfoUpdate(roomId = A_ROOM_ID, beaconId = AN_EVENT_ID_2, isLive = true))
        runCurrent()
        assertThat(engine.sharingRoomIds(A_SESSION_ID).value).isEmpty()
    }

    @Test
    fun `a restored share stopped from another device is dropped locally`() = runTest {
        val session = aSession(A_SESSION_ID)
        val expiryStore = createInMemoryExpiryStore().apply {
            setExpiry(A_SESSION_ID, A_ROOM_ID, Instant.fromEpochMilliseconds(70_000L), AN_EVENT_ID)
        }
        val engine = createEngine(sessions = listOf(session), expiryStore = expiryStore)
        engine.restore()
        runCurrent()
        assertThat(engine.sharingRoomIds(A_SESSION_ID).value).containsExactly(A_ROOM_ID)

        // The restored beacon is stopped from another device, without having been delivered live again.
        session.beaconInfoUpdates.emit(BeaconInfoUpdate(roomId = A_ROOM_ID, beaconId = AN_EVENT_ID_2, isLive = false))
        runCurrent()

        assertThat(engine.sharingRoomIds(A_SESSION_ID).value).isEmpty()
        assertThat(expiryStore.getExpiries(A_SESSION_ID)).isEmpty()
    }

    @Test
    fun `restore does not stop a share started while it is running`() = runTest {
        val session = aSession(A_SESSION_ID)
        val expiryStore = createInMemoryExpiryStore().apply {
            setExpiry(A_SESSION_ID, A_ROOM_ID, Instant.fromEpochMilliseconds(1_000L))
        }
        val engine = createEngine(sessions = listOf(session), expiryStore = expiryStore)

        val start = async { engine.startShare(A_SESSION_ID, A_ROOM_ID, 15.minutes) }
        runCurrent()
        val restore = async { engine.restore() }
        runCurrent()
        session.emitLive(A_ROOM_ID)
        assertThat(start.await().isSuccess).isTrue()
        restore.await()
        runCurrent()

        assertThat(engine.sharingRoomIds(A_SESSION_ID).value).containsExactly(A_ROOM_ID)
        assertThat(expiryStore.getExpiries(A_SESSION_ID)).containsKey(A_ROOM_ID)
        // Only stopped defensively when starting the share.
        assert(session.stopLiveLocationShare).isCalledOnce()
    }

    @Test
    fun `a failure during the restoration is not propagated and keeps the persisted shares`() = runTest {
        val expiryStore = createInMemoryExpiryStore().apply {
            setExpiry(A_SESSION_ID, A_ROOM_ID, Instant.fromEpochMilliseconds(70_000L))
        }
        val engine = createEngine(
            sessions = listOf(aSession(A_SESSION_ID)),
            expiryStore = expiryStore,
            matrixClientProvider = FakeMatrixClientProvider { error("Cannot restore the session") },
        )

        engine.restore()
        engine.restore()

        assertThat(engine.sharingRoomIds(A_SESSION_ID).value).isEmpty()
        assertThat(expiryStore.getExpiries(A_SESSION_ID)).containsKey(A_ROOM_ID)
    }

    @Test
    fun `the shares are moved to the new client when the client is closed`() = runTest {
        val stopService = lambdaRecorder<Unit> { }
        val oldClientScope = CoroutineScope(backgroundScope.coroutineContext + Job(backgroundScope.coroutineContext.job))
        val oldSession = aSession(A_SESSION_ID, sessionCoroutineScope = oldClientScope)
        val newSession = aSession(A_SESSION_ID)
        var currentSession = oldSession
        val engine = createEngine(
            sessions = listOf(oldSession),
            matrixClientProvider = FakeMatrixClientProvider { Result.success(currentSession.client) },
            stopService = stopService,
        )
        startAndEcho(engine, oldSession, A_ROOM_ID)

        // The cache of the session is cleared: the client is closed and a new one is created.
        oldClientScope.cancel()
        currentSession = newSession
        runCurrent()

        assertThat(engine.sharingRoomIds(A_SESSION_ID).value).containsExactly(A_ROOM_ID)
        oldSession.rooms.getValue(A_ROOM_ID).baseRoom.assertDestroyed()
        assert(stopService).isNeverCalled()
        assert(newSession.stopLiveLocationShare).isNeverCalled()
        engine.onLocationUpdate(aLocation)
        assert(newSession.sendLiveLocation).isCalledOnce()
        assert(oldSession.sendLiveLocation).isNeverCalled()

        // The share is stopped on the server with the new client.
        engine.stopShare(A_SESSION_ID, A_ROOM_ID)
        assert(newSession.stopLiveLocationShare).isCalledOnce()
    }

    @Test
    fun `a share restored without beacon id adopts its beacon and detects a replacement`() = runTest {
        val session = aSession(A_SESSION_ID)
        val expiryStore = createInMemoryExpiryStore().apply {
            // Persisted by a version which did not store the beacon id.
            setExpiry(A_SESSION_ID, A_ROOM_ID, Instant.fromEpochMilliseconds(70_000L))
        }
        val engine = createEngine(sessions = listOf(session), expiryStore = expiryStore)
        engine.restore()
        runCurrent()

        // A non live update cannot be matched with the share while its beacon is unknown, it is ignored.
        session.beaconInfoUpdates.emit(BeaconInfoUpdate(roomId = A_ROOM_ID, beaconId = AN_EVENT_ID_2, isLive = false))
        runCurrent()
        assertThat(engine.sharingRoomIds(A_SESSION_ID).value).containsExactly(A_ROOM_ID)

        // The sync delivers the beacon of the share again.
        session.emitLive(A_ROOM_ID)
        runCurrent()
        assertThat(engine.sharingRoomIds(A_SESSION_ID).value).containsExactly(A_ROOM_ID)
        assertThat(expiryStore.getShares(A_SESSION_ID).getValue(A_ROOM_ID).beaconId).isEqualTo(AN_EVENT_ID)

        // Another device starts a new beacon in the room.
        session.beaconInfoUpdates.emit(BeaconInfoUpdate(roomId = A_ROOM_ID, beaconId = AN_EVENT_ID_2, isLive = true))
        runCurrent()
        assertThat(engine.sharingRoomIds(A_SESSION_ID).value).isEmpty()
    }

    @Test
    fun `a share is kept and resumed later when its client is closed and no new client is available yet`() = runTest {
        val stopService = lambdaRecorder<Unit> { }
        val oldClientScope = CoroutineScope(backgroundScope.coroutineContext + Job(backgroundScope.coroutineContext.job))
        val oldSession = aSession(A_SESSION_ID, sessionCoroutineScope = oldClientScope)
        val newSession = aSession(A_SESSION_ID)
        var currentSession = oldSession
        val expiryStore = createInMemoryExpiryStore()
        val engine = createEngine(
            sessions = listOf(oldSession),
            expiryStore = expiryStore,
            matrixClientProvider = FakeMatrixClientProvider { Result.success(currentSession.client) },
            stopService = stopService,
        )
        startAndEcho(engine, oldSession, A_ROOM_ID)

        // The client is closed, and the provider keeps returning it.
        oldClientScope.cancel()
        advanceTimeBy(1.minutes)

        // The share is still live on the server, it is kept so that it is still displayed and can be stopped.
        assertThat(engine.sharingRoomIds(A_SESSION_ID).value).containsExactly(A_ROOM_ID)
        assertThat(expiryStore.getExpiries(A_SESSION_ID)).containsKey(A_ROOM_ID)
        assert(stopService).isNeverCalled()

        // A new client is eventually available.
        currentSession = newSession
        advanceTimeBy(1.minutes)

        assertThat(engine.sharingRoomIds(A_SESSION_ID).value).containsExactly(A_ROOM_ID)
        assert(newSession.stopLiveLocationShare).isNeverCalled()
        engine.onLocationUpdate(aLocation)
        assert(newSession.sendLiveLocation).isCalledOnce()
        assert(stopService).isNeverCalled()
    }

    @Test
    fun `a share is forgotten locally without waiting when its session is signed out`() = runTest {
        val stopService = lambdaRecorder<Unit> { }
        val clientScope = CoroutineScope(backgroundScope.coroutineContext + Job(backgroundScope.coroutineContext.job))
        val session = aSession(A_SESSION_ID, sessionCoroutineScope = clientScope)
        val expiryStore = createInMemoryExpiryStore()
        val sessionStore = InMemorySessionStore(initialList = listOf(aValidSessionData(A_SESSION_ID)))
        var getClientCount = 0
        val engine = createEngine(
            sessions = listOf(session),
            expiryStore = expiryStore,
            sessionStore = sessionStore,
            matrixClientProvider = FakeMatrixClientProvider {
                getClientCount++
                Result.success(session.client)
            },
            stopService = stopService,
        )
        startAndEcho(engine, session, A_ROOM_ID)
        val getClientCountBeforeLogout = getClientCount

        // The token of the session is invalidated, then the client is closed by the logout.
        sessionStore.updateData(aValidSessionData(A_SESSION_ID).copy(isTokenValid = false))
        clientScope.cancel()
        runCurrent()

        assertThat(engine.isSharing.value).isFalse()
        assertThat(getClientCount).isEqualTo(getClientCountBeforeLogout)
        // The share is kept persisted, it cannot be stopped on the server yet.
        assertThat(expiryStore.getExpiries(A_SESSION_ID)).containsKey(A_ROOM_ID)
        assert(stopService).isCalledOnce()
    }

    @Test
    fun `restoring a share does not wait forever for its room, and is retried later`() = runTest {
        val session = aSession(A_SESSION_ID, roomIds = listOf(A_ROOM_ID, A_ROOM_ID_2))
        var isRoomListLoaded = false
        // The room list is not loaded, for instance because the app is offline.
        val client = object : MatrixClient by session.client {
            override suspend fun getJoinedRoom(roomId: RoomId): JoinedRoom? {
                if (roomId == A_ROOM_ID && !isRoomListLoaded) awaitCancellation()
                return session.client.getJoinedRoom(roomId)
            }
        }
        val expiryStore = createInMemoryExpiryStore().apply {
            setExpiry(A_SESSION_ID, A_ROOM_ID, Instant.fromEpochMilliseconds(3_600_000L))
            setExpiry(A_SESSION_ID, A_ROOM_ID_2, Instant.fromEpochMilliseconds(3_600_000L))
        }
        val engine = createEngine(
            sessions = listOf(session),
            expiryStore = expiryStore,
            matrixClientProvider = FakeMatrixClientProvider { Result.success(client) },
        )

        val restore = async { engine.restore() }
        runCurrent()
        // The other room is not blocked by the room waiting for the room list.
        assertThat(engine.sharingRoomIds(A_SESSION_ID).value).containsExactly(A_ROOM_ID_2)

        advanceTimeBy(31.seconds)
        assertThat(restore.isCompleted).isTrue()
        assertThat(expiryStore.getExpiries(A_SESSION_ID)).containsKey(A_ROOM_ID)
        // The room list is eventually loaded.
        isRoomListLoaded = true

        advanceTimeBy(31.seconds)
        assertThat(engine.sharingRoomIds(A_SESSION_ID).value).containsExactly(A_ROOM_ID, A_ROOM_ID_2)
    }

    @Test
    fun `a share is not added when its session is deleted while waiting for the echo`() = runTest {
        val startService = lambdaRecorder<Unit> { }
        val sessionObserver = FakeSessionObserver()
        val session = aSession(A_SESSION_ID)
        val expiryStore = createInMemoryExpiryStore()
        val engine = createEngine(
            sessions = listOf(session),
            expiryStore = expiryStore,
            sessionObserver = sessionObserver,
            startService = startService,
        )

        val result = async { engine.startShare(A_SESSION_ID, A_ROOM_ID, 15.minutes) }
        advanceTimeBy(1.seconds)
        assertThat(result.isCompleted).isFalse()
        sessionObserver.onSessionDeleted(A_SESSION_ID.value, wasLastSession = true)
        // The wait for the echo stops as soon as the client resources are released.
        runCurrent()
        assertThat(result.isCompleted).isTrue()
        runCurrent()

        assertThat(engine.isSharing.value).isFalse()
        assertThat(expiryStore.getExpiries(A_SESSION_ID)).isEmpty()
        assert(startService).isNeverCalled()
        session.rooms.getValue(A_ROOM_ID).baseRoom.assertDestroyed()
    }

    @Test
    fun `a share started while the client is closed is resumed with the new client`() = runTest {
        val oldClientScope = CoroutineScope(backgroundScope.coroutineContext + Job(backgroundScope.coroutineContext.job))
        val oldSession = aSession(A_SESSION_ID, sessionCoroutineScope = oldClientScope)
        val newSession = aSession(A_SESSION_ID)
        var currentSession = oldSession
        val expiryStore = createInMemoryExpiryStore()
        val engine = createEngine(
            sessions = listOf(oldSession),
            expiryStore = expiryStore,
            matrixClientProvider = FakeMatrixClientProvider { Result.success(currentSession.client) },
        )

        val result = async { engine.startShare(A_SESSION_ID, A_ROOM_ID, 15.minutes) }
        advanceTimeBy(1.seconds)
        assertThat(result.isCompleted).isFalse()
        // The cache of the session is cleared while waiting for the echo.
        oldClientScope.cancel()
        currentSession = newSession
        runCurrent()
        assertThat(result.await().isSuccess).isTrue()
        runCurrent()

        assertThat(engine.sharingRoomIds(A_SESSION_ID).value).containsExactly(A_ROOM_ID)
        assertThat(expiryStore.getShares(A_SESSION_ID).getValue(A_ROOM_ID).beaconId).isEqualTo(AN_EVENT_ID)
        oldSession.rooms.getValue(A_ROOM_ID).baseRoom.assertDestroyed()
        assert(newSession.stopLiveLocationShare).isNeverCalled()
        engine.onLocationUpdate(aLocation)
        assert(newSession.sendLiveLocation).isCalledOnce()
        assert(oldSession.sendLiveLocation).isNeverCalled()
    }

    @Test
    fun `the service keeps running while the restoration of a share is retried`() = runTest {
        val startService = lambdaRecorder<Unit> { }
        val stopService = lambdaRecorder<Unit> { }
        val session = aSession(A_SESSION_ID)
        var isClientAvailable = false
        val expiryStore = createInMemoryExpiryStore().apply {
            setExpiry(A_SESSION_ID, A_ROOM_ID, Instant.fromEpochMilliseconds(3_600_000L))
        }
        val engine = createEngine(
            sessions = listOf(session),
            expiryStore = expiryStore,
            matrixClientProvider = FakeMatrixClientProvider {
                if (isClientAvailable) Result.success(session.client) else Result.failure(IllegalStateException("Offline"))
            },
            startService = startService,
            stopService = stopService,
        )

        engine.restore()
        runCurrent()
        // The share is still live on the server: the service must keep running, it may not be allowed to start again later.
        assertThat(engine.sharingRoomIds(A_SESSION_ID).value).isEmpty()
        assertThat(engine.isSharing.value).isTrue()

        isClientAvailable = true
        advanceTimeBy(31.seconds)

        assertThat(engine.sharingRoomIds(A_SESSION_ID).value).containsExactly(A_ROOM_ID)
        assertThat(engine.isSharing.value).isTrue()
        assert(startService).isCalledOnce()
        assert(stopService).isNeverCalled()
    }

    @Test
    fun `the service is stopped once a share which cannot be restored has expired`() = runTest {
        val stopService = lambdaRecorder<Unit> { }
        val clock = FakeSystemClock(epochMillisResult = 10_000L)
        val expiryStore = createInMemoryExpiryStore().apply {
            setExpiry(A_SESSION_ID, A_ROOM_ID, Instant.fromEpochMilliseconds(70_000L))
        }
        val engine = createEngine(
            sessions = listOf(aSession(A_SESSION_ID)),
            expiryStore = expiryStore,
            clock = clock,
            matrixClientProvider = FakeMatrixClientProvider { Result.failure(IllegalStateException("Offline")) },
            stopService = stopService,
        )
        engine.restore()
        runCurrent()
        assertThat(engine.isSharing.value).isTrue()

        clock.epochMillisResult = 80_000L
        advanceTimeBy(31.seconds)

        assertThat(engine.isSharing.value).isFalse()
        assertThat(expiryStore.getExpiries(A_SESSION_ID)).isEmpty()
        assert(stopService).isCalledOnce()
    }

    @Test
    fun `stopping a share does not wait for its restoration`() = runTest {
        val session = aSession(A_SESSION_ID)
        var getRoomCount = 0
        // The first request of the room waits for the room list, which is not loaded, for instance because the app is offline.
        val client = object : MatrixClient by session.client {
            override suspend fun getJoinedRoom(roomId: RoomId): JoinedRoom? {
                if (getRoomCount++ == 0) awaitCancellation()
                return session.client.getJoinedRoom(roomId)
            }
        }
        val expiryStore = createInMemoryExpiryStore().apply {
            setExpiry(A_SESSION_ID, A_ROOM_ID, Instant.fromEpochMilliseconds(3_600_000L))
        }
        val engine = createEngine(
            sessions = listOf(session),
            expiryStore = expiryStore,
            matrixClientProvider = FakeMatrixClientProvider { Result.success(client) },
        )
        val restore = async { engine.restore() }
        runCurrent()
        assertThat(restore.isCompleted).isFalse()

        val stop = async { engine.stopShare(A_SESSION_ID, A_ROOM_ID) }
        // It does not wait for the room requested by the restoration.
        advanceTimeBy(1.seconds)

        assertThat(stop.isCompleted).isTrue()
        assertThat(stop.await().isSuccess).isTrue()
        assert(session.stopLiveLocationShare).isCalledOnce()

        // The restoration does not resume the stopped share.
        advanceTimeBy(31.seconds)
        assertThat(restore.isCompleted).isTrue()
        advanceTimeBy(31.seconds)
        assertThat(engine.isSharing.value).isFalse()
        assertThat(expiryStore.getExpiries(A_SESSION_ID)).isEmpty()
    }

    @Test
    fun `the shares of a session are restored once it is available again`() = runTest {
        val session = aSession(A_SESSION_ID)
        val sessionStore = InMemorySessionStore(initialList = listOf(aValidSessionData(A_SESSION_ID).copy(isTokenValid = false)))
        val expiryStore = createInMemoryExpiryStore().apply {
            setExpiry(A_SESSION_ID, A_ROOM_ID, Instant.fromEpochMilliseconds(3_600_000L))
        }
        val engine = createEngine(sessions = listOf(session), expiryStore = expiryStore, sessionStore = sessionStore)
        engine.restore()
        runCurrent()
        assertThat(engine.isSharing.value).isFalse()
        assertThat(expiryStore.getExpiries(A_SESSION_ID)).containsKey(A_ROOM_ID)

        // The user signs in again.
        sessionStore.updateData(aValidSessionData(A_SESSION_ID))
        runCurrent()

        assertThat(engine.sharingRoomIds(A_SESSION_ID).value).containsExactly(A_ROOM_ID)
        assert(session.stopLiveLocationShare).isNeverCalled()
    }

    @Test
    fun `the restoration is done again if the sessions could not be read`() = runTest {
        val session = aSession(A_SESSION_ID)
        val inMemorySessionStore = InMemorySessionStore(initialList = listOf(aValidSessionData(A_SESSION_ID)))
        var canReadSessions = false
        val sessionStore = object : SessionStore by inMemorySessionStore {
            override suspend fun getAllSessions(): List<SessionData> {
                if (!canReadSessions) error("Cannot read the sessions")
                return inMemorySessionStore.getAllSessions()
            }
        }
        val expiryStore = createInMemoryExpiryStore().apply {
            setExpiry(A_SESSION_ID, A_ROOM_ID, Instant.fromEpochMilliseconds(3_600_000L))
        }
        val engine = createEngine(sessions = listOf(session), expiryStore = expiryStore, sessionStore = sessionStore)
        engine.restore()
        runCurrent()
        assertThat(engine.isSharing.value).isFalse()

        canReadSessions = true
        engine.restore()
        runCurrent()

        assertThat(engine.sharingRoomIds(A_SESSION_ID).value).containsExactly(A_ROOM_ID)
    }

    @Test
    fun `unrecoverable error also stops the shares whose restoration is retried`() = runTest {
        val startService = lambdaRecorder<Unit> { }
        val stopService = lambdaRecorder<Unit> { }
        val session = aSession(A_SESSION_ID)
        var isClientAvailable = false
        val expiryStore = createInMemoryExpiryStore().apply {
            setExpiry(A_SESSION_ID, A_ROOM_ID, Instant.fromEpochMilliseconds(3_600_000L))
        }
        val engine = createEngine(
            sessions = listOf(session),
            expiryStore = expiryStore,
            matrixClientProvider = FakeMatrixClientProvider {
                if (isClientAvailable) Result.success(session.client) else Result.failure(IllegalStateException("Offline"))
            },
            startService = startService,
            stopService = stopService,
        )
        engine.restore()
        runCurrent()
        assertThat(engine.isSharing.value).isTrue()

        // For instance, the location permission is revoked.
        engine.onUnrecoverableError()
        assertThat(expiryStore.getExpiries(A_SESSION_ID)).isEmpty()

        // The client is available again, the share is not resumed.
        isClientAvailable = true
        advanceTimeBy(1.minutes)

        assertThat(engine.isSharing.value).isFalse()
        assertThat(engine.sharingRoomIds(A_SESSION_ID).value).isEmpty()
        assert(startService).isCalledOnce()
        assert(stopService).isCalledOnce()
    }

    @Test
    fun `the echo of the first share of a session is received when it is delivered right away`() = runTest {
        // The updates are hot, as the ones of the SDK: an update emitted without collector is lost.
        val beaconInfoUpdates = MutableSharedFlow<BeaconInfoUpdate>(extraBufferCapacity = 10)
        val fakeRoom = FakeJoinedRoom()
        // The echo is delivered before the start of the share returns, without suspending.
        val room = object : JoinedRoom by fakeRoom {
            override suspend fun stopLiveLocationShare(): Result<Unit> = Result.success(Unit)
            override suspend fun startLiveLocationShare(durationMillis: Long): Result<EventId> {
                beaconInfoUpdates.tryEmit(BeaconInfoUpdate(roomId = A_ROOM_ID, beaconId = AN_EVENT_ID, isLive = true))
                return Result.success(AN_EVENT_ID)
            }
        }
        val client = FakeMatrixClient(
            sessionId = A_SESSION_ID,
            sessionCoroutineScope = backgroundScope,
            ownBeaconInfoUpdates = beaconInfoUpdates,
        ).apply {
            givenGetRoomResult(A_ROOM_ID, room)
        }
        val engine = createEngine(
            sessions = emptyList(),
            sessionStore = InMemorySessionStore(initialList = listOf(aValidSessionData(A_SESSION_ID))),
            matrixClientProvider = FakeMatrixClientProvider { Result.success(client) },
        )

        val result = async { engine.startShare(A_SESSION_ID, A_ROOM_ID, 15.minutes) }
        advanceTimeBy(1.seconds)

        // The share does not wait for the echo timeout.
        assertThat(result.isCompleted).isTrue()
        assertThat(result.await().isSuccess).isTrue()
        // The beacon has been seen live, so its stop from another device is detected.
        beaconInfoUpdates.emit(BeaconInfoUpdate(roomId = A_ROOM_ID, beaconId = AN_EVENT_ID_2, isLive = false))
        runCurrent()
        assertThat(engine.sharingRoomIds(A_SESSION_ID).value).isEmpty()
    }

    private suspend fun TestScope.startAndEcho(
        engine: LiveLocationShareEngine,
        session: TestSession,
        roomId: RoomId,
        duration: Duration = 15.minutes,
    ) {
        val result = async { engine.startShare(session.sessionId, roomId, duration) }
        runCurrent()
        session.emitLive(roomId)
        assertThat(result.await().isSuccess).isTrue()
        runCurrent()
    }

    private fun TestScope.aSession(
        sessionId: SessionId,
        roomIds: List<RoomId> = listOf(A_ROOM_ID),
        sendLiveLocationResult: Result<Unit> = Result.success(Unit),
        sessionCoroutineScope: CoroutineScope = backgroundScope,
        stopLiveLocationShareResult: () -> Result<Unit> = { Result.success(Unit) },
        startLiveLocationShareResult: () -> Result<EventId> = { Result.success(AN_EVENT_ID) },
    ): TestSession {
        val stopLiveLocationShare = lambdaRecorder<Result<Unit>> { stopLiveLocationShareResult() }
        val sendLiveLocation = lambdaRecorder<String, Result<Unit>> { sendLiveLocationResult }
        val beaconInfoUpdates = MutableSharedFlow<BeaconInfoUpdate>(replay = 1)
        val rooms = roomIds.associateWith {
            FakeJoinedRoom(
                startLiveLocationShareResult = { startLiveLocationShareResult() },
                stopLiveLocationShareResult = stopLiveLocationShare,
                sendLiveLocationResult = sendLiveLocation,
            )
        }
        val client = FakeMatrixClient(
            sessionId = sessionId,
            sessionCoroutineScope = sessionCoroutineScope,
            ownBeaconInfoUpdates = beaconInfoUpdates,
        ).apply {
            rooms.forEach { (roomId, room) -> givenGetRoomResult(roomId, room) }
        }
        return TestSession(
            sessionId = sessionId,
            client = client,
            rooms = rooms,
            beaconInfoUpdates = beaconInfoUpdates,
            stopLiveLocationShare = stopLiveLocationShare,
            sendLiveLocation = sendLiveLocation,
        )
    }

    private fun aValidSessionData(sessionId: SessionId) = aSessionData(sessionId = sessionId.value, isTokenValid = true)

    private fun TestScope.createEngine(
        sessions: List<TestSession>,
        expiryStore: LiveLocationExpiryStore = createInMemoryExpiryStore(),
        clock: FakeSystemClock = FakeSystemClock(epochMillisResult = 10_000L),
        sessionObserver: FakeSessionObserver = FakeSessionObserver(),
        sessionStore: SessionStore = InMemorySessionStore(initialList = sessions.map { aValidSessionData(it.sessionId) }),
        startService: () -> Unit = {},
        stopService: () -> Unit = {},
        matrixClientProvider: FakeMatrixClientProvider? = null,
        isInForeground: Flow<Boolean> = MutableStateFlow(false),
        hasLocationPermission: () -> Boolean = { true },
        appCoroutineScope: CoroutineScope = backgroundScope,
    ): LiveLocationShareEngine {
        val clients = sessions.associate { it.sessionId to it.client }
        val engine = LiveLocationShareEngine(
            matrixClientProvider = matrixClientProvider ?: FakeMatrixClientProvider { sessionId ->
                clients[sessionId]?.let { Result.success(it) } ?: Result.failure(IllegalStateException("No session $sessionId"))
            },
            expiryStore = expiryStore,
            sessionStore = sessionStore,
            sessionObserver = sessionObserver,
            clock = clock,
            appCoroutineScope = appCoroutineScope,
            isInForeground = isInForeground,
            startService = startService,
            hasLocationPermission = hasLocationPermission,
        )
        // Like LiveLocationSharingService, which stops itself once nothing is shared anymore.
        engine.isSharing
            .dropWhile { isSharing -> !isSharing }
            .filter { isSharing -> !isSharing }
            .onEach { stopService() }
            .launchIn(backgroundScope)
        return engine
    }
}

internal class TestSession(
    val sessionId: SessionId,
    val client: FakeMatrixClient,
    val rooms: Map<RoomId, FakeJoinedRoom>,
    val beaconInfoUpdates: MutableSharedFlow<BeaconInfoUpdate>,
    val stopLiveLocationShare: LambdaNoParamRecorder<Result<Unit>>,
    val sendLiveLocation: LambdaOneParamRecorder<String, Result<Unit>>,
) {
    suspend fun emitLive(roomId: RoomId) {
        beaconInfoUpdates.emit(BeaconInfoUpdate(roomId = roomId, beaconId = AN_EVENT_ID, isLive = true))
    }
}

internal fun createInMemoryExpiryStore(): LiveLocationExpiryStore {
    val preferenceDataStoreFactory = object : PreferenceDataStoreFactory {
        override fun create(name: String): DataStore<Preferences> {
            var preferences: Preferences = emptyPreferences()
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
    return LiveLocationExpiryStore(preferenceDataStoreFactory)
}
