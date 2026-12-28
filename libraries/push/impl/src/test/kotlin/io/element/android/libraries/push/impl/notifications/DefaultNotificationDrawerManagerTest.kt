/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.push.impl.notifications

import android.app.Notification
import android.service.notification.StatusBarNotification
import androidx.compose.ui.graphics.Color
import com.google.common.truth.Truth.assertThat
import io.element.android.features.enterprise.api.EnterpriseService
import io.element.android.features.enterprise.test.FakeEnterpriseService
import io.element.android.libraries.matrix.api.core.EventId
import io.element.android.libraries.matrix.api.core.RoomId
import io.element.android.libraries.matrix.api.room.RoomInfo
import io.element.android.libraries.matrix.test.AN_EVENT_ID
import io.element.android.libraries.matrix.test.AN_EVENT_ID_2
import io.element.android.libraries.matrix.test.A_ROOM_ID
import io.element.android.libraries.matrix.test.A_ROOM_ID_2
import io.element.android.libraries.matrix.test.A_SESSION_ID
import io.element.android.libraries.matrix.test.A_SESSION_ID_2
import io.element.android.libraries.matrix.test.A_THREAD_ID
import io.element.android.libraries.matrix.test.A_THREAD_ID_2
import io.element.android.libraries.matrix.test.A_TIMESTAMP
import io.element.android.libraries.matrix.test.FakeMatrixClient
import io.element.android.libraries.matrix.test.FakeMatrixClientProvider
import io.element.android.libraries.matrix.test.room.aRoomInfo
import io.element.android.libraries.matrix.ui.components.aMatrixUser
import io.element.android.libraries.matrixmedia.test.FakeImageLoaderHolder
import io.element.android.libraries.preferences.api.store.AppPreferencesStore
import io.element.android.libraries.preferences.test.InMemoryAppPreferencesStore
import io.element.android.libraries.push.api.notifications.NotificationIdProvider
import io.element.android.libraries.push.impl.notifications.factories.NotificationAccountParams
import io.element.android.libraries.push.impl.notifications.factories.NotificationCreator
import io.element.android.libraries.push.impl.notifications.factories.aNotificationAccountParams
import io.element.android.libraries.push.impl.notifications.fake.FakeActiveNotificationsProvider
import io.element.android.libraries.push.impl.notifications.fake.FakeNotificationCreator
import io.element.android.libraries.push.impl.notifications.fake.FakeNotificationDisplayer
import io.element.android.libraries.push.impl.notifications.fake.FakeRoomGroupMessageCreator
import io.element.android.libraries.push.impl.notifications.fake.FakeSummaryGroupMessageCreator
import io.element.android.libraries.push.impl.notifications.fixtures.A_NOTIFICATION
import io.element.android.libraries.push.impl.notifications.fixtures.aFallbackNotifiableEvent
import io.element.android.libraries.push.impl.notifications.fixtures.aNotifiableMessageEvent
import io.element.android.libraries.push.impl.notifications.fixtures.aSimpleNotifiableEvent
import io.element.android.libraries.push.impl.notifications.fixtures.anInviteNotifiableEvent
import io.element.android.libraries.push.impl.notifications.model.FallbackNotifiableEvent
import io.element.android.libraries.push.impl.notifications.model.NotifiableEvent
import io.element.android.libraries.sessionstorage.api.SessionStore
import io.element.android.libraries.sessionstorage.api.observer.SessionObserver
import io.element.android.libraries.sessionstorage.test.InMemorySessionStore
import io.element.android.libraries.sessionstorage.test.observer.FakeSessionObserver
import io.element.android.services.analytics.test.FakeAnalyticsService
import io.element.android.services.appnavstate.api.AppNavigationState
import io.element.android.services.appnavstate.api.AppNavigationStateService
import io.element.android.services.appnavstate.test.FakeAppNavigationStateService
import io.element.android.services.appnavstate.test.aNavigationState
import io.element.android.services.appnavstate.test.anAppNavigationState
import io.element.android.services.toolbox.test.systemclock.A_FAKE_TIMESTAMP
import io.element.android.tests.testutils.lambda.LambdaThreeParamsRecorder
import io.element.android.tests.testutils.lambda.LambdaTwoParamsRecorder
import io.element.android.tests.testutils.lambda.any
import io.element.android.tests.testutils.lambda.lambdaRecorder
import io.element.android.tests.testutils.lambda.value
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DefaultNotificationDrawerManagerTest {
    @Test
    fun `clearAllEvents should have no effect when queue is empty`() = runTest {
        val defaultNotificationDrawerManager = createDefaultNotificationDrawerManager()
        defaultNotificationDrawerManager.clearAllEvents(A_SESSION_ID)
    }

    @Test
    fun `cover all APIs`() = runTest {
        // For now just call all the API. Later, add more valuable tests.
        val matrixUser = aMatrixUser(id = A_SESSION_ID.value, displayName = "alice", avatarUrl = "mxc://data")
        val mockRoomGroupMessageCreator = FakeRoomGroupMessageCreator(
            createRoomMessageResult = lambdaRecorder { notificationAccountParams, _, roomId, _, _, existingNotification ->
                assertThat(notificationAccountParams.user).isEqualTo(matrixUser)
                assertThat(roomId).isEqualTo(A_ROOM_ID)
                assertThat(existingNotification).isNull()
                Notification()
            }
        )
        val summaryGroupMessageCreator = FakeSummaryGroupMessageCreator()
        val defaultNotificationDrawerManager = createDefaultNotificationDrawerManager(
            roomGroupMessageCreator = mockRoomGroupMessageCreator,
            summaryGroupMessageCreator = summaryGroupMessageCreator,
        )
        defaultNotificationDrawerManager.clearAllMessagesEvents(A_SESSION_ID)
        defaultNotificationDrawerManager.clearAllMessagesEvents(A_SESSION_ID)
        defaultNotificationDrawerManager.clearEvent(A_SESSION_ID, AN_EVENT_ID)
        defaultNotificationDrawerManager.clearEvent(A_SESSION_ID, AN_EVENT_ID)
        defaultNotificationDrawerManager.clearMessagesForRoom(A_SESSION_ID, A_ROOM_ID)
        defaultNotificationDrawerManager.clearMessagesForRoom(A_SESSION_ID, A_ROOM_ID)
        defaultNotificationDrawerManager.clearMembershipNotificationForSession(A_SESSION_ID)
        defaultNotificationDrawerManager.clearMembershipNotificationForRoom(A_SESSION_ID, A_ROOM_ID)
        defaultNotificationDrawerManager.clearMembershipNotificationForRoom(A_SESSION_ID, A_ROOM_ID)
        defaultNotificationDrawerManager.onNotifiableEventReceived(aNotifiableMessageEvent())
        // Add the same Event again (will be ignored)
        defaultNotificationDrawerManager.onNotifiableEventReceived(aNotifiableMessageEvent())
    }

    @Test
    fun `react to applicationStateChange`() = runTest {
        // For now just call all the API. Later, add more valuable tests.
        val appNavigationStateService = FakeAppNavigationStateService()
        createDefaultNotificationDrawerManager(
            appNavigationStateService = appNavigationStateService
        )
        appNavigationStateService.emitNavigationState(AppNavigationState(aNavigationState(), isInForeground = true))
        runCurrent()
        appNavigationStateService.emitNavigationState(AppNavigationState(aNavigationState(A_SESSION_ID), isInForeground = true))
        runCurrent()
        appNavigationStateService.emitNavigationState(AppNavigationState(aNavigationState(A_SESSION_ID, A_ROOM_ID), isInForeground = true))
        runCurrent()
        appNavigationStateService.emitNavigationState(
            AppNavigationState(
                aNavigationState(A_SESSION_ID, A_ROOM_ID, A_THREAD_ID),
                isInForeground = true
            )
        )
        runCurrent()
        // Like a user sign out
        appNavigationStateService.emitNavigationState(AppNavigationState(aNavigationState(), isInForeground = true))
        runCurrent()
    }

    @Test
    fun `when MatrixClient has no cached user name and avatar, the profile is loaded to render the notification`() = runTest {
        val matrixClient = FakeMatrixClient(
            userDisplayName = null,
            userAvatarUrl = null,
        )
        val matrixClientProvider = FakeMatrixClientProvider(getClient = { Result.success(matrixClient) })
        val messageCreator = FakeRoomGroupMessageCreator()
        val defaultNotificationDrawerManager = createDefaultNotificationDrawerManager(
            matrixClientProvider = matrixClientProvider,
            roomGroupMessageCreator = messageCreator,
            enterpriseService = FakeEnterpriseService(
                initialBrandColor = Color.Red,
            )
        )
        // Gets a display name from MatrixClient.getUserProfile
        matrixClient.givenGetProfileResult(A_SESSION_ID, Result.success(aMatrixUser(id = A_SESSION_ID.value, displayName = "alice")))
        defaultNotificationDrawerManager.onNotifiableEventReceived(aNotifiableMessageEvent())

        // Uses the user id as a fallback value since display name is blank
        matrixClient.givenGetProfileResult(A_SESSION_ID, Result.success(aMatrixUser(id = A_SESSION_ID.value, displayName = "")))
        defaultNotificationDrawerManager.onNotifiableEventReceived(aNotifiableMessageEvent())

        // Uses the user id as a fallback value since the result fails
        matrixClient.givenGetProfileResult(A_SESSION_ID, Result.failure(IllegalStateException("Failed to get profile")))
        defaultNotificationDrawerManager.onNotifiableEventReceived(aNotifiableMessageEvent())

        messageCreator.createRoomMessageResult.assertions()
            .isCalledExactly(3)
            .withSequence(
                listOf(
                    value(aNotificationAccountParams(user = aMatrixUser(id = A_SESSION_ID.value, displayName = "alice"))),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                ),
                listOf(
                    value(aNotificationAccountParams(user = aMatrixUser(id = A_SESSION_ID.value, displayName = ""))),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                ),
                listOf(
                    value(aNotificationAccountParams(user = aMatrixUser(id = A_SESSION_ID.value, displayName = null, avatarUrl = null))),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                ),
            )
    }

    @Test
    fun `clearSummaryNotificationIfNeeded will run after clearing all other notifications`() = runTest {
        val cancelNotificationResult = lambdaRecorder<String?, Int, Unit> { _, _ -> }
        val notificationDisplayer = FakeNotificationDisplayer(
            cancelNotificationResult = cancelNotificationResult,
        )
        val summaryId = NotificationIdProvider.getSummaryNotificationId(A_SESSION_ID)
        val roomMessageId = NotificationIdProvider.getRoomMessagesNotificationId(A_SESSION_ID)
        val activeNotificationsProvider = FakeActiveNotificationsProvider(
            getSummaryNotificationResult = {
                mockk {
                    every { id } returns summaryId
                }
            },
            countResult = { 1 },
        )
        val defaultNotificationDrawerManager = createDefaultNotificationDrawerManager(
            notificationDisplayer = notificationDisplayer,
            activeNotificationsProvider = activeNotificationsProvider,
        )

        // Ask to clear all existing message notifications. Since only the summary notification is left, it should be cleared
        defaultNotificationDrawerManager.clearAllMessagesEvents(A_SESSION_ID)

        // Verify we asked to cancel the notification with summaryId
        cancelNotificationResult.assertions().isCalledExactly(2).withSequence(
            listOf(value(null), value(roomMessageId)),
            listOf(value(null), value(summaryId)),
        )
    }

    @Test
    fun `when a session is signed out, clearAllEvent is invoked`() = runTest {
        val cancelNotificationResult = lambdaRecorder<String?, Int, Unit> { _, _ -> }
        val notificationDisplayer = FakeNotificationDisplayer(
            cancelNotificationResult = cancelNotificationResult,
        )
        val summaryId = NotificationIdProvider.getSummaryNotificationId(A_SESSION_ID)
        val activeNotificationsProvider = FakeActiveNotificationsProvider(
            getNotificationsForSessionResult = {
                listOf(
                    mockk {
                        every { id } returns summaryId
                        every { tag } returns null
                    },
                )
            },
            countResult = { 1 },
        )
        val sessionObserver = FakeSessionObserver()
        createDefaultNotificationDrawerManager(
            notificationDisplayer = notificationDisplayer,
            activeNotificationsProvider = activeNotificationsProvider,
            sessionObserver = sessionObserver,
        )
        // Simulate a session sign out
        sessionObserver.onSessionDeleted(A_SESSION_ID.value)
        // Verify we asked to cancel the notification with summaryId
        cancelNotificationResult.assertions().isCalledExactly(1).withSequence(
            listOf(value(null), value(summaryId)),
        )
    }

    @Test
    fun `when the application is in background, all events trigger a notification`() = testOnNotifiableEventReceived(
        appNavigationState = anAppNavigationState(
            navigationState = aNavigationState(sessionId = A_SESSION_ID),
            isInForeground = false,
        ),
        notifiableEvents = listOf(
            aFallbackNotifiableEvent(sessionId = A_SESSION_ID),
            aFallbackNotifiableEvent(sessionId = A_SESSION_ID_2),
            anInviteNotifiableEvent(sessionId = A_SESSION_ID),
            anInviteNotifiableEvent(sessionId = A_SESSION_ID_2),
            aSimpleNotifiableEvent(sessionId = A_SESSION_ID),
            aSimpleNotifiableEvent(sessionId = A_SESSION_ID_2),
            aNotifiableMessageEvent(sessionId = A_SESSION_ID),
            aNotifiableMessageEvent(sessionId = A_SESSION_ID_2),
            aNotifiableMessageEvent(sessionId = A_SESSION_ID, threadId = A_THREAD_ID),
            aNotifiableMessageEvent(sessionId = A_SESSION_ID_2, threadId = A_THREAD_ID_2),
        ),
        shouldEmitNotification = true,
        extraInvocationsForNotificationSummary = 2,
    )

    @Test
    fun `fallback event is ignored when the room list is displayed`() = testOnNotifiableEventReceived(
        appNavigationState = anAppNavigationState(
            navigationState = aNavigationState(sessionId = A_SESSION_ID),
        ),
        notifiableEvents = listOf(aFallbackNotifiableEvent(sessionId = A_SESSION_ID)),
        shouldEmitNotification = false,
    )

    @Test
    fun `fallback event is not ignored when a room is displayed`() = testOnNotifiableEventReceived(
        appNavigationState = anAppNavigationState(
            navigationState = aNavigationState(sessionId = A_SESSION_ID, roomId = A_ROOM_ID),
        ),
        notifiableEvents = listOf(aFallbackNotifiableEvent(sessionId = A_SESSION_ID)),
        shouldEmitNotification = true,
    )

    @Test
    fun `fallback event for other session is not ignored when the room list is displayed`() = testOnNotifiableEventReceived(
        appNavigationState = anAppNavigationState(
            navigationState = aNavigationState(sessionId = A_SESSION_ID_2),
        ),
        notifiableEvents = listOf(aFallbackNotifiableEvent(sessionId = A_SESSION_ID)),
        shouldEmitNotification = true,
    )

    @Test
    fun `invite notifiable event is emits a notification when the room list is displayed`() = testOnNotifiableEventReceived(
        appNavigationState = anAppNavigationState(
            navigationState = aNavigationState(sessionId = A_SESSION_ID),
        ),
        notifiableEvents = listOf(anInviteNotifiableEvent(sessionId = A_SESSION_ID)),
        shouldEmitNotification = true,
        extraInvocationsForNotificationSummary = 1,
    )

    @Test
    fun `invite notifiable event does not emit a notification when the same room is displayed`() = testOnNotifiableEventReceived(
        appNavigationState = anAppNavigationState(
            navigationState = aNavigationState(sessionId = A_SESSION_ID, roomId = A_ROOM_ID),
        ),
        notifiableEvents = listOf(
            anInviteNotifiableEvent(
                sessionId = A_SESSION_ID,
                roomId = A_ROOM_ID,
            )
        ),
        shouldEmitNotification = false,
    )

    @Test
    fun `invite notifiable event emits a notification when another room is displayed`() = testOnNotifiableEventReceived(
        appNavigationState = anAppNavigationState(
            navigationState = aNavigationState(sessionId = A_SESSION_ID, roomId = A_ROOM_ID_2),
        ),
        notifiableEvents = listOf(
            anInviteNotifiableEvent(
                sessionId = A_SESSION_ID,
                roomId = A_ROOM_ID,
            )
        ),
        shouldEmitNotification = true,
        extraInvocationsForNotificationSummary = 1,
    )

    @Test
    fun `simple notifiable event is emits a notification when the room list is displayed`() = testOnNotifiableEventReceived(
        appNavigationState = anAppNavigationState(
            navigationState = aNavigationState(sessionId = A_SESSION_ID),
        ),
        notifiableEvents = listOf(aSimpleNotifiableEvent(sessionId = A_SESSION_ID)),
        shouldEmitNotification = true,
        extraInvocationsForNotificationSummary = 1,
    )

    @Test
    fun `simple notifiable event does not emit a notification when the same room is displayed`() = testOnNotifiableEventReceived(
        appNavigationState = anAppNavigationState(
            navigationState = aNavigationState(sessionId = A_SESSION_ID, roomId = A_ROOM_ID),
        ),
        notifiableEvents = listOf(
            aSimpleNotifiableEvent(
                sessionId = A_SESSION_ID,
                roomId = A_ROOM_ID,
            )
        ),
        shouldEmitNotification = false,
    )

    @Test
    fun `simple notifiable event emits a notification when another room is displayed`() = testOnNotifiableEventReceived(
        appNavigationState = anAppNavigationState(
            navigationState = aNavigationState(sessionId = A_SESSION_ID, roomId = A_ROOM_ID_2),
        ),
        notifiableEvents = listOf(
            aSimpleNotifiableEvent(
                sessionId = A_SESSION_ID,
                roomId = A_ROOM_ID,
            )
        ),
        shouldEmitNotification = true,
        extraInvocationsForNotificationSummary = 1,
    )

    @Test
    fun `notifiable event is emits a notification when the room list is displayed`() = testOnNotifiableEventReceived(
        appNavigationState = anAppNavigationState(
            navigationState = aNavigationState(sessionId = A_SESSION_ID),
        ),
        notifiableEvents = listOf(aNotifiableMessageEvent(sessionId = A_SESSION_ID)),
        shouldEmitNotification = true,
        extraInvocationsForNotificationSummary = 1,
    )

    @Test
    fun `notifiable event does not emit a notification when the same room is displayed`() = testOnNotifiableEventReceived(
        appNavigationState = anAppNavigationState(
            navigationState = aNavigationState(sessionId = A_SESSION_ID, roomId = A_ROOM_ID),
        ),
        notifiableEvents = listOf(
            aNotifiableMessageEvent(
                sessionId = A_SESSION_ID,
                roomId = A_ROOM_ID,
            )
        ),
        shouldEmitNotification = false,
    )

    @Test
    fun `notifiable event for a thread emits a notification when the same room is displayed`() = testOnNotifiableEventReceived(
        appNavigationState = anAppNavigationState(
            navigationState = aNavigationState(sessionId = A_SESSION_ID, roomId = A_ROOM_ID),
        ),
        notifiableEvents = listOf(
            aNotifiableMessageEvent(
                sessionId = A_SESSION_ID,
                roomId = A_ROOM_ID,
                threadId = A_THREAD_ID,
            )
        ),
        shouldEmitNotification = true,
        extraInvocationsForNotificationSummary = 1,
    )

    @Test
    fun `notifiable event for a thread does not emit a notification when the same thread is displayed`() = testOnNotifiableEventReceived(
        appNavigationState = anAppNavigationState(
            navigationState = aNavigationState(sessionId = A_SESSION_ID, roomId = A_ROOM_ID, threadId = A_THREAD_ID),
        ),
        notifiableEvents = listOf(
            aNotifiableMessageEvent(
                sessionId = A_SESSION_ID,
                roomId = A_ROOM_ID,
                threadId = A_THREAD_ID,
            )
        ),
        shouldEmitNotification = false,
    )

    @Test
    fun `notifiable event for a thread emits a notification when another thread is displayed`() = testOnNotifiableEventReceived(
        appNavigationState = anAppNavigationState(
            navigationState = aNavigationState(sessionId = A_SESSION_ID, roomId = A_ROOM_ID, threadId = A_THREAD_ID_2),
        ),
        notifiableEvents = listOf(
            aNotifiableMessageEvent(
                sessionId = A_SESSION_ID,
                roomId = A_ROOM_ID,
                threadId = A_THREAD_ID,
            )
        ),
        shouldEmitNotification = true,
        extraInvocationsForNotificationSummary = 1,
    )

    @Test
    fun `notifiable event for a thread emits a notification when a thread of another room is displayed`() = testOnNotifiableEventReceived(
        appNavigationState = anAppNavigationState(
            navigationState = aNavigationState(sessionId = A_SESSION_ID, roomId = A_ROOM_ID_2, threadId = A_THREAD_ID_2),
        ),
        notifiableEvents = listOf(
            aNotifiableMessageEvent(
                sessionId = A_SESSION_ID,
                roomId = A_ROOM_ID,
                threadId = A_THREAD_ID,
            )
        ),
        shouldEmitNotification = true,
        extraInvocationsForNotificationSummary = 1,
    )

    @Test
    fun `notifiable event emits a notification when another room is displayed`() = testOnNotifiableEventReceived(
        appNavigationState = anAppNavigationState(
            navigationState = aNavigationState(sessionId = A_SESSION_ID, roomId = A_ROOM_ID_2),
        ),
        notifiableEvents = listOf(
            aNotifiableMessageEvent(
                sessionId = A_SESSION_ID,
                roomId = A_ROOM_ID,
            )
        ),
        shouldEmitNotification = true,
        extraInvocationsForNotificationSummary = 1,
    )

    @Test
    fun `when the notification content is hidden, a noisy message event produces a noisy fallback notification`() = testHiddenContentNotifiableEventReceived(
        notifiableEvent = aNotifiableMessageEvent(noisy = true),
        expectedFallbackEvent = anExpectedFallbackNotifiableEvent(noisy = true, timestamp = A_TIMESTAMP),
    )

    @Test
    fun `when the notification content is hidden, a silent message event produces a silent fallback notification`() = testHiddenContentNotifiableEventReceived(
        notifiableEvent = aNotifiableMessageEvent(noisy = false),
        expectedFallbackEvent = anExpectedFallbackNotifiableEvent(noisy = false, timestamp = A_TIMESTAMP),
    )

    @Test
    fun `when the notification content is hidden, a noisy invite event produces a noisy fallback notification`() = testHiddenContentNotifiableEventReceived(
        notifiableEvent = anInviteNotifiableEvent(noisy = true),
        expectedFallbackEvent = anExpectedFallbackNotifiableEvent(noisy = true, timestamp = 0),
    )

    @Test
    fun `when the notification content is hidden, a silent invite event produces a silent fallback notification`() = testHiddenContentNotifiableEventReceived(
        notifiableEvent = anInviteNotifiableEvent(noisy = false),
        expectedFallbackEvent = anExpectedFallbackNotifiableEvent(noisy = false, timestamp = 0),
    )

    @Test
    fun `when the notification content is hidden, a noisy simple event produces a noisy fallback notification`() = testHiddenContentNotifiableEventReceived(
        notifiableEvent = aSimpleNotifiableEvent(noisy = true),
        expectedFallbackEvent = anExpectedFallbackNotifiableEvent(noisy = true, timestamp = 0),
    )

    @Test
    fun `when the notification content is hidden, a silent simple event produces a silent fallback notification`() = testHiddenContentNotifiableEventReceived(
        notifiableEvent = aSimpleNotifiableEvent(noisy = false),
        expectedFallbackEvent = anExpectedFallbackNotifiableEvent(noisy = false, timestamp = 0),
    )

    @Test
    fun `when the notification content is hidden, a noisy fallback event stays noisy`() = testHiddenContentNotifiableEventReceived(
        notifiableEvent = aFallbackNotifiableEvent(noisy = true),
        expectedFallbackEvent = anExpectedFallbackNotifiableEvent(noisy = true, timestamp = A_FAKE_TIMESTAMP),
    )

    @Test
    fun `when the notification content is hidden, a silent fallback event stays silent`() = testHiddenContentNotifiableEventReceived(
        notifiableEvent = aFallbackNotifiableEvent(noisy = false),
        expectedFallbackEvent = anExpectedFallbackNotifiableEvent(noisy = false, timestamp = A_FAKE_TIMESTAMP),
    )

    @Test
    fun `when the notification content is hidden, all the events are grouped into a single fallback notification`() = runTest {
        val createFallbackNotificationResult = aCreateFallbackNotificationRecorder()
        val sut = createHiddenContentNotificationDrawerManager(createFallbackNotificationResult)
        sut.onNotifiableEventsReceived(
            listOf(
                aNotifiableMessageEvent(noisy = false),
                aNotifiableMessageEvent(eventId = AN_EVENT_ID_2, noisy = true),
            )
        )
        createFallbackNotificationResult.assertions()
            .isCalledOnce()
            .with(
                value(null),
                any(),
                value(
                    listOf(
                        anExpectedFallbackNotifiableEvent(noisy = false, timestamp = A_TIMESTAMP),
                        anExpectedFallbackNotifiableEvent(eventId = AN_EVENT_ID_2, noisy = true, timestamp = A_TIMESTAMP),
                    )
                ),
            )
    }

    @Test
    fun `when the notification content is shown, no fallback notification is created`() = runTest {
        val createFallbackNotificationResult = aCreateFallbackNotificationRecorder()
        val sut = createDefaultNotificationDrawerManager(
            appNavigationStateService = FakeAppNavigationStateService(
                initialAppNavigationState = anAppNavigationState(isInForeground = false),
            ),
            notificationCreator = FakeNotificationCreator(
                createFallbackNotificationResult = createFallbackNotificationResult,
            ),
            appPreferencesStore = InMemoryAppPreferencesStore(showNotificationContent = true),
        )
        sut.onNotifiableEventsReceived(listOf(aNotifiableMessageEvent(noisy = true)))
        createFallbackNotificationResult.assertions().isNeverCalled()
    }

    @Test
    fun `clearReadRoomsNotifications cancels notifications of rooms without unread counts`() = runTest {
        val cancelNotificationResult = lambdaRecorder<String?, Int, Unit> { _, _ -> }
        val sut = createClearReadRoomsManager(
            cancelNotificationResult = cancelNotificationResult,
            notifications = listOf(aRoomStatusBarNotification(A_ROOM_ID, 1)),
            roomInfo = aRoomInfo(id = A_ROOM_ID),
        )
        sut.clearReadRoomsNotifications(A_SESSION_ID)
        runCurrent()
        cancelNotificationResult.assertions().isCalledOnce().with(value(A_ROOM_ID.value), value(1))
    }

    @Test
    fun `clearReadRoomsNotifications keeps notifications of rooms with unread messages`() = testKeepsNotification(
        aRoomInfo(id = A_ROOM_ID, numUnreadMessages = 1)
    )

    @Test
    fun `clearReadRoomsNotifications keeps notifications of rooms with unread notifications`() =
        testKeepsNotification(aRoomInfo(id = A_ROOM_ID, numUnreadNotifications = 1))

    @Test
    fun `clearReadRoomsNotifications keeps notifications of rooms with unread mentions`() = testKeepsNotification(
        aRoomInfo(id = A_ROOM_ID, numUnreadMentions = 1)
    )

    @Test
    fun `clearReadRoomsNotifications keeps notifications when the room info is not found`() = testKeepsNotification(null)

    @Test
    fun `clearReadRoomsNotifications does nothing when the client cannot be restored`() = runTest {
        val cancelNotificationResult = lambdaRecorder<String?, Int, Unit> { _, _ -> }
        val sut = createClearReadRoomsManager(
            cancelNotificationResult = cancelNotificationResult,
            notifications = listOf(aRoomStatusBarNotification(A_ROOM_ID, 1)),
            roomInfo = aRoomInfo(id = A_ROOM_ID),
            clientResult = Result.failure(IllegalStateException("No client")),
        )
        sut.clearReadRoomsNotifications(A_SESSION_ID)
        runCurrent()
        cancelNotificationResult.assertions().isNeverCalled()
    }

    @Test
    fun `clearReadRoomsNotifications ignores notifications not linked to a room`() = runTest {
        val cancelNotificationResult = lambdaRecorder<String?, Int, Unit> { _, _ -> }
        val sut = createClearReadRoomsManager(
            cancelNotificationResult = cancelNotificationResult,
            notifications = listOf(
                mockk<StatusBarNotification> {
                    every { id } returns 1
                    every { tag } returns null
                },
            ),
            roomInfo = aRoomInfo(id = A_ROOM_ID),
        )
        sut.clearReadRoomsNotifications(A_SESSION_ID)
        runCurrent()
        cancelNotificationResult.assertions().isNeverCalled()
    }

    @Test
    fun `clearReadRoomsNotifications cancels thread notifications of rooms without unread counts`() = runTest {
        val cancelNotificationResult = lambdaRecorder<String?, Int, Unit> { _, _ -> }
        val threadTag = "$A_ROOM_ID|$A_THREAD_ID"
        val sut = createClearReadRoomsManager(
            cancelNotificationResult = cancelNotificationResult,
            notifications = listOf(
                mockk<StatusBarNotification> {
                    every { id } returns 1
                    every { tag } returns threadTag
                },
            ),
            roomInfo = aRoomInfo(id = A_ROOM_ID),
        )
        sut.clearReadRoomsNotifications(A_SESSION_ID)
        runCurrent()
        cancelNotificationResult.assertions().isCalledOnce().with(value(threadTag), value(1))
    }

    @Test
    fun `clearReadRoomsNotifications ignores notifications whose tag is not a room id`() = runTest {
        val cancelNotificationResult = lambdaRecorder<String?, Int, Unit> { _, _ -> }
        val sut = createClearReadRoomsManager(
            cancelNotificationResult = cancelNotificationResult,
            notifications = listOf(
                mockk<StatusBarNotification> {
                    every { id } returns 1
                    every { tag } returns AN_EVENT_ID.value
                },
            ),
            roomInfo = aRoomInfo(id = A_ROOM_ID),
        )
        sut.clearReadRoomsNotifications(A_SESSION_ID)
        runCurrent()
        cancelNotificationResult.assertions().isNeverCalled()
    }

    @Test
    fun `clearReadRoomsNotifications clears the summary when it is the only notification left`() = runTest {
        val cancelNotificationResult = lambdaRecorder<String?, Int, Unit> { _, _ -> }
        val summaryId = NotificationIdProvider.getSummaryNotificationId(A_SESSION_ID)
        val sut = createClearReadRoomsManager(
            cancelNotificationResult = cancelNotificationResult,
            notifications = listOf(aRoomStatusBarNotification(A_ROOM_ID, 1)),
            roomInfo = aRoomInfo(id = A_ROOM_ID),
            summaryNotification = mockk { every { id } returns summaryId },
            count = 1,
        )
        sut.clearReadRoomsNotifications(A_SESSION_ID)
        runCurrent()
        cancelNotificationResult.assertions().isCalledExactly(2).withSequence(
            listOf(value(A_ROOM_ID.value), value(1)),
            listOf(value(null), value(summaryId)),
        )
    }

    private fun testKeepsNotification(roomInfo: RoomInfo?) = runTest {
        val cancelNotificationResult = lambdaRecorder<String?, Int, Unit> { _, _ -> }
        val sut = createClearReadRoomsManager(
            cancelNotificationResult = cancelNotificationResult,
            notifications = listOf(aRoomStatusBarNotification(A_ROOM_ID, 1)),
            roomInfo = roomInfo,
        )
        sut.clearReadRoomsNotifications(A_SESSION_ID)
        runCurrent()
        cancelNotificationResult.assertions().isNeverCalled()
    }

    private fun aRoomStatusBarNotification(roomId: RoomId, notificationId: Int): StatusBarNotification = mockk {
        every { id } returns notificationId
        every { tag } returns roomId.value
    }

    private fun TestScope.createClearReadRoomsManager(
        cancelNotificationResult: LambdaTwoParamsRecorder<String?, Int, Unit>,
        notifications: List<StatusBarNotification>,
        roomInfo: RoomInfo?,
        clientResult: Result<FakeMatrixClient>? = null,
        summaryNotification: StatusBarNotification? = null,
        count: Int = notifications.size,
    ): DefaultNotificationDrawerManager {
        val matrixClient = FakeMatrixClient().apply {
            getRoomInfoLambda = { roomId -> Result.success(roomInfo?.takeIf { it.id == roomId }) }
        }
        return createDefaultNotificationDrawerManager(
            notificationDisplayer = FakeNotificationDisplayer(cancelNotificationResult = cancelNotificationResult),
            activeNotificationsProvider = FakeActiveNotificationsProvider(
                getNotificationsForSessionResult = { notifications },
                getSummaryNotificationResult = { summaryNotification },
                countResult = { count },
            ),
            matrixClientProvider = FakeMatrixClientProvider(getClient = { clientResult ?: Result.success(matrixClient) }),
        )
    }

    /**
     * The content of the original event must be stripped, only the noisy flag, the ids and the timestamp are kept.
     */
    private fun anExpectedFallbackNotifiableEvent(
        eventId: EventId = AN_EVENT_ID,
        noisy: Boolean,
        timestamp: Long,
    ) = aFallbackNotifiableEvent(
        eventId = eventId,
        description = null,
        canBeReplaced = false,
        noisy = noisy,
        timestamp = timestamp,
        cause = null,
    )

    private fun aCreateFallbackNotificationRecorder() =
        lambdaRecorder<Notification?, NotificationAccountParams, List<FallbackNotifiableEvent>, Notification> { _, _, _ -> A_NOTIFICATION }

    private fun TestScope.createHiddenContentNotificationDrawerManager(
        createFallbackNotificationResult: LambdaThreeParamsRecorder<Notification?, NotificationAccountParams, List<FallbackNotifiableEvent>, Notification>,
    ) = createDefaultNotificationDrawerManager(
        appNavigationStateService = FakeAppNavigationStateService(
            initialAppNavigationState = anAppNavigationState(isInForeground = false),
        ),
        notificationCreator = FakeNotificationCreator(
            createFallbackNotificationResult = createFallbackNotificationResult,
        ),
        appPreferencesStore = InMemoryAppPreferencesStore(showNotificationContent = false),
    )

    private fun testHiddenContentNotifiableEventReceived(
        notifiableEvent: NotifiableEvent,
        expectedFallbackEvent: FallbackNotifiableEvent,
    ) = runTest {
        val createFallbackNotificationResult = aCreateFallbackNotificationRecorder()
        val sut = createHiddenContentNotificationDrawerManager(createFallbackNotificationResult)
        sut.onNotifiableEventsReceived(listOf(notifiableEvent))
        createFallbackNotificationResult.assertions()
            .isCalledOnce()
            .with(value(null), any(), value(listOf(expectedFallbackEvent)))
    }

    private fun testOnNotifiableEventReceived(
        appNavigationState: AppNavigationState,
        notifiableEvents: List<NotifiableEvent>,
        shouldEmitNotification: Boolean,
        extraInvocationsForNotificationSummary: Int = 0,
    ) = runTest {
        val showNotificationResult = lambdaRecorder<String?, Int, Notification, Boolean> { _, _, _ ->
            true
        }
        val defaultNotificationDrawerManager = createDefaultNotificationDrawerManager(
            appNavigationStateService = FakeAppNavigationStateService(
                initialAppNavigationState = appNavigationState,
            ),
            notificationDisplayer = FakeNotificationDisplayer(
                showNotificationResult = showNotificationResult,
            )
        )
        defaultNotificationDrawerManager.onNotifiableEventsReceived(notifiableEvents)
        showNotificationResult.assertions().isCalledExactly(
            if (shouldEmitNotification) {
                notifiableEvents.size + extraInvocationsForNotificationSummary
            } else {
                0
            }
        )
    }
}

fun TestScope.createDefaultNotificationDrawerManager(
    notificationDisplayer: NotificationDisplayer = FakeNotificationDisplayer(),
    notificationRenderer: NotificationRenderer? = null,
    notificationCreator: NotificationCreator = FakeNotificationCreator(),
    appNavigationStateService: AppNavigationStateService = FakeAppNavigationStateService(),
    roomGroupMessageCreator: RoomGroupMessageCreator = FakeRoomGroupMessageCreator(),
    summaryGroupMessageCreator: SummaryGroupMessageCreator = FakeSummaryGroupMessageCreator(),
    activeNotificationsProvider: FakeActiveNotificationsProvider = FakeActiveNotificationsProvider(),
    matrixClientProvider: FakeMatrixClientProvider = FakeMatrixClientProvider(),
    sessionStore: SessionStore = InMemorySessionStore(),
    enterpriseService: EnterpriseService = FakeEnterpriseService(),
    sessionObserver: SessionObserver = FakeSessionObserver(),
    analyticsService: FakeAnalyticsService = FakeAnalyticsService(),
    appPreferencesStore: AppPreferencesStore = InMemoryAppPreferencesStore(),
): DefaultNotificationDrawerManager {
    return DefaultNotificationDrawerManager(
        notificationDisplayer = notificationDisplayer,
        notificationRenderer = notificationRenderer ?: NotificationRenderer(
            notificationDisplayer = notificationDisplayer,
            notificationDataFactory = DefaultNotificationDataFactory(
                notificationCreator = notificationCreator,
                roomGroupMessageCreator = roomGroupMessageCreator,
                summaryGroupMessageCreator = summaryGroupMessageCreator,
                activeNotificationsProvider = activeNotificationsProvider,
            ),
            enterpriseService = enterpriseService,
            sessionStore = sessionStore,
            analyticsService = analyticsService,
        ),
        appNavigationStateService = appNavigationStateService,
        coroutineScope = backgroundScope,
        matrixClientProvider = matrixClientProvider,
        imageLoaderHolder = FakeImageLoaderHolder(),
        activeNotificationsProvider = activeNotificationsProvider,
        appPreferencesStore = appPreferencesStore,
        sessionObserver = sessionObserver,
    )
}
