/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2021-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.push.impl.notifications

import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import com.google.common.truth.Truth.assertThat
import io.element.android.libraries.matrix.api.core.EventId
import io.element.android.libraries.matrix.api.user.MatrixUser
import io.element.android.libraries.matrix.test.AN_EVENT_ID
import io.element.android.libraries.matrix.test.A_ROOM_ID
import io.element.android.libraries.matrix.test.A_SESSION_ID
import io.element.android.libraries.matrixmedia.test.FakeImageLoader
import io.element.android.libraries.push.impl.notifications.factories.aNotificationAccountParams
import io.element.android.libraries.push.impl.notifications.factories.withEventId
import io.element.android.libraries.push.impl.notifications.fake.FakeActiveNotificationsProvider
import io.element.android.libraries.push.impl.notifications.fake.FakeNotificationCreator
import io.element.android.libraries.push.impl.notifications.fake.FakeRoomGroupMessageCreator
import io.element.android.libraries.push.impl.notifications.fake.FakeSummaryGroupMessageCreator
import io.element.android.libraries.push.impl.notifications.fixtures.aFallbackNotifiableEvent
import io.element.android.libraries.push.impl.notifications.fixtures.aNotifiableMessageEvent
import io.element.android.libraries.push.impl.notifications.fixtures.aSimpleNotifiableEvent
import io.element.android.libraries.push.impl.notifications.fixtures.anInviteNotifiableEvent
import io.element.android.tests.testutils.robolectric.RobolectricTest
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.robolectric.RuntimeEnvironment

private val MY_AVATAR_URL: String? = null

private val AN_INVITATION_EVENT = anInviteNotifiableEvent(roomId = A_ROOM_ID)
private val A_SIMPLE_EVENT = aSimpleNotifiableEvent(eventId = AN_EVENT_ID)
private val A_MESSAGE_EVENT = aNotifiableMessageEvent(eventId = AN_EVENT_ID, roomId = A_ROOM_ID)
private val A_FALLBACK_EVENT = aFallbackNotifiableEvent()

class NotificationDataFactoryTest : RobolectricTest() {
    private val notificationCreator = FakeNotificationCreator()
    private val fakeRoomGroupMessageCreator = FakeRoomGroupMessageCreator()
    private val fakeSummaryGroupMessageCreator = FakeSummaryGroupMessageCreator()
    private val activeNotificationsProvider = FakeActiveNotificationsProvider()

    private val notificationDataFactory = DefaultNotificationDataFactory(
        notificationCreator = notificationCreator,
        roomGroupMessageCreator = fakeRoomGroupMessageCreator,
        summaryGroupMessageCreator = fakeSummaryGroupMessageCreator,
        activeNotificationsProvider = activeNotificationsProvider,
    )

    @Test
    fun `given a room invitation when mapping to notification then it's added`() = testWith(notificationDataFactory) {
        val expectedNotification = notificationCreator.createRoomInvitationNotificationResult(
            aNotificationAccountParams(),
            AN_INVITATION_EVENT,
        )
        val roomInvitation = listOf(AN_INVITATION_EVENT)
        val result = toNotifications(roomInvitation, aNotificationAccountParams())

        assertThat(result).isEqualTo(
            listOf(
                OneShotNotification(
                    notification = expectedNotification,
                    tag = A_ROOM_ID.value,
                    isNoisy = AN_INVITATION_EVENT.noisy,
                    timestamp = AN_INVITATION_EVENT.timestamp
                )
            )
        )
    }

    @Test
    fun `given a fallback invitation when mapping to notification then it's added`() = testWith(notificationDataFactory) {
        val fallbackEvents = listOf(A_FALLBACK_EVENT)
        val expectedNotification = notificationCreator.createFallbackNotificationResult(
            null,
            aNotificationAccountParams(),
            fallbackEvents,
        )
        val result = toNotification(fallbackEvents, aNotificationAccountParams())
        assertThat(result).isEqualTo(
            OneShotNotification(
                notification = expectedNotification,
                tag = "FALLBACK",
                isNoisy = false,
                timestamp = A_FALLBACK_EVENT.timestamp
            )
        )
    }

    @Test
    fun `given a simple event when mapping to notification then it's added`() = testWith(notificationDataFactory) {
        val expectedNotification = notificationCreator.createRoomInvitationNotificationResult(
            aNotificationAccountParams(),
            AN_INVITATION_EVENT,
        )
        val result = toNotifications(listOf(A_SIMPLE_EVENT), aNotificationAccountParams())
        assertThat(result).containsExactly(
            OneShotNotification(
                notification = expectedNotification,
                tag = AN_EVENT_ID.value,
                isNoisy = A_SIMPLE_EVENT.noisy,
                timestamp = AN_INVITATION_EVENT.timestamp
            )
        )
    }

    @Test
    fun `given room with message when mapping to notification then delegates to room group message creator`() = testWith(notificationDataFactory) {
        val events = listOf(A_MESSAGE_EVENT)
        val expectedNotification = RoomNotification(
            notification = fakeRoomGroupMessageCreator.createRoomMessage(
                notificationAccountParams = aNotificationAccountParams(
                    user = MatrixUser(A_SESSION_ID, A_SESSION_ID.value, MY_AVATAR_URL),
                ),
                events = events,
                roomId = A_ROOM_ID,
                threadId = null,
                imageLoader = FakeImageLoader(),
                existingNotification = null,
            ),
            roomId = A_ROOM_ID,
            messageCount = events.size,
            latestTimestamp = events.maxOf { it.timestamp },
            shouldBing = events.any { it.noisy },
            threadId = null,
        )
        val fakeImageLoader = FakeImageLoader()
        val result = toNotifications(
            messages = listOf(A_MESSAGE_EVENT),
            notificationAccountParams = aNotificationAccountParams(
                user = MatrixUser(A_SESSION_ID, A_SESSION_ID.value, MY_AVATAR_URL),
            ),
            imageLoader = fakeImageLoader,
        )

        assertThat(result.size).isEqualTo(1)
        assertThat(result.first().isDataEqualTo(expectedNotification)).isTrue()
        assertThat(fakeImageLoader.getExecutedRequestsData()).isEmpty()
    }

    @Test
    fun `given a room with only redacted events when mapping to notification then is Empty`() = testWith(notificationDataFactory) {
        val redactedRoom = A_MESSAGE_EVENT.copy(isRedacted = true)
        val fakeImageLoader = FakeImageLoader()
        val result = toNotifications(
            messages = listOf(redactedRoom),
            notificationAccountParams = aNotificationAccountParams(
                user = MatrixUser(A_SESSION_ID, A_SESSION_ID.value, MY_AVATAR_URL),
            ),
            imageLoader = fakeImageLoader,
        )
        assertThat(result).isEmpty()
        assertThat(fakeImageLoader.getExecutedRequestsData()).isEmpty()
    }

    @Test
    fun `given a room with redacted and non redacted message events when mapping to notification then redacted events are removed`() = testWith(
        notificationDataFactory
    ) {
        val roomWithRedactedMessage = listOf(
            A_MESSAGE_EVENT.copy(isRedacted = true),
            A_MESSAGE_EVENT.copy(eventId = EventId("\$not-redacted")),
        )
        val withRedactedRemoved = listOf(A_MESSAGE_EVENT.copy(eventId = EventId("\$not-redacted")))
        val expectedNotification = RoomNotification(
            notification = fakeRoomGroupMessageCreator.createRoomMessage(
                notificationAccountParams = aNotificationAccountParams(
                    user = MatrixUser(A_SESSION_ID, A_SESSION_ID.value, MY_AVATAR_URL),
                ),
                events = withRedactedRemoved,
                roomId = A_ROOM_ID,
                threadId = null,
                imageLoader = FakeImageLoader(),
                existingNotification = null,
            ),
            roomId = A_ROOM_ID,
            messageCount = withRedactedRemoved.size,
            latestTimestamp = withRedactedRemoved.maxOf { it.timestamp },
            shouldBing = withRedactedRemoved.any { it.noisy },
            threadId = null,
        )

        val fakeImageLoader = FakeImageLoader()
        val result = toNotifications(
            messages = roomWithRedactedMessage,
            notificationAccountParams = aNotificationAccountParams(
                user = MatrixUser(A_SESSION_ID, A_SESSION_ID.value, MY_AVATAR_URL),
            ),
            imageLoader = fakeImageLoader,
        )

        assertThat(result.size).isEqualTo(1)
        assertThat(result.first().isDataEqualTo(expectedNotification)).isTrue()
        assertThat(fakeImageLoader.getExecutedRequestsData()).isEmpty()
    }

    @Test
    fun `given only an edit of a message which is not displayed when mapping to notification then is Empty`() = testWith(notificationDataFactory) {
        val result = toNotifications(
            messages = listOf(anEditOf(AN_EVENT_ID)),
            imageLoader = FakeImageLoader(),
            notificationAccountParams = aNotificationAccountParams(),
        )
        assertThat(result).isEmpty()
        fakeRoomGroupMessageCreator.createRoomMessageResult.assertions().isNeverCalled()
    }

    @Test
    fun `given an edit received with its original message when mapping to notification then both are rendered`() = testWith(notificationDataFactory) {
        val result = toNotifications(
            messages = listOf(A_MESSAGE_EVENT, anEditOf(AN_EVENT_ID), anEditOf(EventId("\$notDisplayed"), eventId = EventId("\$anotherEdit"))),
            imageLoader = FakeImageLoader(),
            notificationAccountParams = aNotificationAccountParams(),
        )
        assertThat(result.single().messageCount).isEqualTo(2)
    }

    @Test
    fun `given an edit of a displayed message when mapping to notification then it is rendered`() {
        val existingNotification = NotificationCompat.Builder(RuntimeEnvironment.getApplication(), "aChannel")
            .setStyle(
                NotificationCompat.MessagingStyle(Person.Builder().setName("me").build())
                    .addMessage(NotificationCompat.MessagingStyle.Message("A message", 0L, null as Person?).withEventId(AN_EVENT_ID.value))
            )
            .build()
        val statusBarNotification = mockk<StatusBarNotification> {
            every { notification } returns existingNotification
        }
        val factory = DefaultNotificationDataFactory(
            notificationCreator = notificationCreator,
            roomGroupMessageCreator = fakeRoomGroupMessageCreator,
            summaryGroupMessageCreator = fakeSummaryGroupMessageCreator,
            activeNotificationsProvider = FakeActiveNotificationsProvider(
                getMessageNotificationsForRoomResult = { _, _, _ -> listOf(statusBarNotification) },
            ),
        )
        testWith(factory) {
            val result = toNotifications(
                messages = listOf(anEditOf(AN_EVENT_ID)),
                imageLoader = FakeImageLoader(),
                notificationAccountParams = aNotificationAccountParams(),
            )
            assertThat(result.single().messageCount).isEqualTo(1)
        }
    }

    private fun anEditOf(editedEventId: EventId, eventId: EventId = EventId("\$anEdit")) = A_MESSAGE_EVENT.copy(
        eventId = eventId,
        editedEventId = editedEventId,
        body = "An edited message",
    )
}

fun <T> testWith(receiver: T, block: suspend T.() -> Unit) {
    runTest {
        receiver.block()
    }
}
