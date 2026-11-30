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
import io.element.android.libraries.matrix.api.core.RoomId
import io.element.android.libraries.matrix.api.core.SessionId
import io.element.android.libraries.matrix.api.room.location.BeaconInfoUpdate
import io.element.android.libraries.matrix.api.room.location.LiveLocationException
import io.element.android.libraries.matrix.test.AN_EVENT_ID
import io.element.android.libraries.matrix.test.AN_EVENT_ID_2
import io.element.android.libraries.matrix.test.A_ROOM_ID
import io.element.android.libraries.matrix.test.A_ROOM_ID_2
import io.element.android.libraries.matrix.test.A_SESSION_ID
import io.element.android.libraries.matrix.test.A_SESSION_ID_2
import io.element.android.libraries.matrix.test.FakeMatrixClient
import io.element.android.libraries.matrix.test.FakeMatrixClientProvider
import io.element.android.libraries.matrix.test.room.FakeJoinedRoom
import io.element.android.libraries.preferences.api.store.PreferenceDataStoreFactory
import io.element.android.libraries.sessionstorage.test.InMemorySessionStore
import io.element.android.libraries.sessionstorage.test.aSessionData
import io.element.android.libraries.sessionstorage.test.observer.FakeSessionObserver
import io.element.android.services.toolbox.test.systemclock.FakeSystemClock
import io.element.android.tests.testutils.lambda.LambdaNoParamRecorder
import io.element.android.tests.testutils.lambda.LambdaOneParamRecorder
import io.element.android.tests.testutils.lambda.assert
import io.element.android.tests.testutils.lambda.lambdaRecorder
import io.element.android.tests.testutils.lambda.value
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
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
    fun `a non live update for the beacon drops the share locally`() = runTest {
        val stopService = lambdaRecorder<Unit> { }
        val session = aSession(A_SESSION_ID)
        val engine = createEngine(sessions = listOf(session), stopService = stopService)
        startAndEcho(engine, session, A_ROOM_ID)

        session.beaconInfoUpdates.emit(BeaconInfoUpdate(roomId = A_ROOM_ID, beaconId = AN_EVENT_ID, isLive = false))
        runCurrent()

        assertThat(engine.sharingRoomIds(A_SESSION_ID).value).isEmpty()
        assert(stopService).isCalledOnce()
    }

    @Test
    fun `a new live beacon from another device drops the share locally`() = runTest {
        val session = aSession(A_SESSION_ID)
        val engine = createEngine(sessions = listOf(session))
        startAndEcho(engine, session, A_ROOM_ID)

        // A late non live update of a previous beacon is ignored.
        session.beaconInfoUpdates.emit(BeaconInfoUpdate(roomId = A_ROOM_ID, beaconId = AN_EVENT_ID_2, isLive = false))
        runCurrent()
        assertThat(engine.sharingRoomIds(A_SESSION_ID).value).containsExactly(A_ROOM_ID)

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
        // If the share had been replaced by a restored one, its beacon id would be unknown and this update would stop it.
        session.beaconInfoUpdates.emit(BeaconInfoUpdate(roomId = A_ROOM_ID, beaconId = AN_EVENT_ID_2, isLive = false))
        runCurrent()

        assertThat(engine.sharingRoomIds(A_SESSION_ID).value).containsExactly(A_ROOM_ID)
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
    ): TestSession {
        val stopLiveLocationShare = lambdaRecorder<Result<Unit>> { Result.success(Unit) }
        val sendLiveLocation = lambdaRecorder<String, Result<Unit>> { sendLiveLocationResult }
        val beaconInfoUpdates = MutableSharedFlow<BeaconInfoUpdate>(replay = 1)
        val rooms = roomIds.associateWith {
            FakeJoinedRoom(
                startLiveLocationShareResult = { Result.success(AN_EVENT_ID) },
                stopLiveLocationShareResult = stopLiveLocationShare,
                sendLiveLocationResult = sendLiveLocation,
            )
        }
        val client = FakeMatrixClient(
            sessionId = sessionId,
            sessionCoroutineScope = backgroundScope,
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

    private fun TestScope.createEngine(
        sessions: List<TestSession>,
        expiryStore: LiveLocationExpiryStore = createInMemoryExpiryStore(),
        clock: FakeSystemClock = FakeSystemClock(epochMillisResult = 10_000L),
        sessionObserver: FakeSessionObserver = FakeSessionObserver(),
        startService: () -> Unit = {},
        stopService: () -> Unit = {},
    ): LiveLocationShareEngine {
        val clients = sessions.associate { it.sessionId to it.client }
        return LiveLocationShareEngine(
            matrixClientProvider = FakeMatrixClientProvider { sessionId ->
                clients[sessionId]?.let { Result.success(it) } ?: Result.failure(IllegalStateException("No session $sessionId"))
            },
            expiryStore = expiryStore,
            sessionStore = InMemorySessionStore(
                initialList = sessions.map { aSessionData(sessionId = it.sessionId.value) },
            ),
            sessionObserver = sessionObserver,
            clock = clock,
            appCoroutineScope = backgroundScope,
            startService = startService,
            stopService = stopService,
        )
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
