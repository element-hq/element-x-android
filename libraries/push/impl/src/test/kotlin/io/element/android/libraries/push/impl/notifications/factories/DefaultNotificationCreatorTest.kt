/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.push.impl.notifications.factories

import android.app.Notification
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.google.common.truth.Truth.assertThat
import io.element.android.appconfig.NotificationConfig
import io.element.android.features.enterprise.api.EnterpriseService
import io.element.android.features.enterprise.test.FakeEnterpriseService
import io.element.android.libraries.core.coroutine.CoroutineDispatchers
import io.element.android.libraries.core.meta.BuildMeta
import io.element.android.libraries.matrix.api.core.EventId
import io.element.android.libraries.matrix.api.core.SessionId
import io.element.android.libraries.matrix.test.AN_EVENT_ID
import io.element.android.libraries.matrix.test.AN_EVENT_ID_2
import io.element.android.libraries.matrix.test.A_COLOR_INT
import io.element.android.libraries.matrix.test.A_ROOM_ID
import io.element.android.libraries.matrix.test.A_SESSION_ID
import io.element.android.libraries.matrix.test.A_THREAD_ID
import io.element.android.libraries.matrix.test.core.aBuildMeta
import io.element.android.libraries.matrix.ui.components.aMatrixUser
import io.element.android.libraries.matrixmedia.test.FakeImageLoader
import io.element.android.libraries.matrixmedia.test.FakeInitialsAvatarBitmapGenerator
import io.element.android.libraries.push.api.notifications.NotificationBitmapLoader
import io.element.android.libraries.push.impl.notifications.DefaultNotificationBitmapLoader
import io.element.android.libraries.push.impl.notifications.NotificationActionIds
import io.element.android.libraries.push.impl.notifications.RoomEventGroupInfo
import io.element.android.libraries.push.impl.notifications.channels.DefaultNotificationChannels
import io.element.android.libraries.push.impl.notifications.channels.FakeNotificationChannels
import io.element.android.libraries.push.impl.notifications.channels.NotificationChannels
import io.element.android.libraries.push.impl.notifications.factories.action.AcceptInvitationActionFactory
import io.element.android.libraries.push.impl.notifications.factories.action.MarkAsReadActionFactory
import io.element.android.libraries.push.impl.notifications.factories.action.QuickReplyActionFactory
import io.element.android.libraries.push.impl.notifications.factories.action.RejectInvitationActionFactory
import io.element.android.libraries.push.impl.notifications.fixtures.aFallbackNotifiableEvent
import io.element.android.libraries.push.impl.notifications.fixtures.aNotifiableMessageEvent
import io.element.android.libraries.push.impl.notifications.model.InviteNotifiableEvent
import io.element.android.libraries.push.impl.notifications.model.NotifiableMessageEvent
import io.element.android.libraries.push.impl.notifications.model.SimpleNotifiableEvent
import io.element.android.libraries.push.impl.notifications.shortcut.createShortcutId
import io.element.android.services.toolbox.test.sdk.FakeBuildVersionSdkIntProvider
import io.element.android.services.toolbox.test.strings.FakeStringProvider
import io.element.android.services.toolbox.test.systemclock.A_FAKE_TIMESTAMP
import io.element.android.services.toolbox.test.systemclock.FakeSystemClock
import io.element.android.tests.testutils.lambda.lambdaRecorder
import io.element.android.tests.testutils.lambda.value
import io.element.android.tests.testutils.robolectric.RobolectricTest
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.robolectric.RuntimeEnvironment

class DefaultNotificationCreatorTest : RobolectricTest() {
    @Test
    fun `test createDiagnosticNotification`() {
        val sut = createNotificationCreator()
        val result = sut.createDiagnosticNotification(
            color = A_COLOR_INT,
        )
        result.commonAssertions(
            expectedGroup = null,
            expectedCategory = NotificationCompat.CATEGORY_STATUS,
        )
    }

    @Test
    fun `test createUnregistrationNotification`() {
        val sut = createNotificationCreator()
        val matrixUser = aMatrixUser()
        val result = sut.createUnregistrationNotification(
            notificationAccountParams = aNotificationAccountParams(
                user = matrixUser,
            ),
        )
        result.commonAssertions(
            expectedGroup = matrixUser.userId.value,
            expectedCategory = NotificationCompat.CATEGORY_ERROR,
        )
    }

    @Test
    fun `test createFallbackNotification`() {
        val channelIdForMessage = lambdaRecorder<SessionId, Boolean, String> { _, _ -> A_CHANNEL_ID }
        val sut = createNotificationCreator(
            notificationChannels = FakeNotificationChannels(channelIdForMessage = channelIdForMessage),
        )
        val result = sut.createFallbackNotification(
            existingNotification = null,
            notificationAccountParams = aNotificationAccountParams(),
            fallbackNotifiableEvents = listOf(
                aFallbackNotifiableEvent(),
            )
        )
        result.commonAssertions(
            expectedCategory = null,
        )
        assertThat(result.channelId).isEqualTo(A_CHANNEL_ID)
        // The notification must be posted on the silent channel.
        channelIdForMessage.assertions().isCalledOnce().with(value(A_SESSION_ID), value(false))
    }

    @Test
    fun `test createFallbackNotification noisy`() {
        val channelIdForMessage = lambdaRecorder<SessionId, Boolean, String> { _, _ -> A_CHANNEL_ID }
        val sut = createNotificationCreator(
            notificationChannels = FakeNotificationChannels(channelIdForMessage = channelIdForMessage),
        )
        val result = sut.createFallbackNotification(
            existingNotification = null,
            notificationAccountParams = aNotificationAccountParams(),
            fallbackNotifiableEvents = listOf(
                aFallbackNotifiableEvent(noisy = true),
            )
        )
        result.commonAssertions(
            expectedCategory = null,
        )
        assertThat(result.channelId).isEqualTo(A_CHANNEL_ID)
        // The notification must be posted on the noisy channel.
        channelIdForMessage.assertions().isCalledOnce().with(value(A_SESSION_ID), value(true))
    }

    @Test
    fun `test createFallbackNotification is noisy when at least one event is noisy`() {
        val channelIdForMessage = lambdaRecorder<SessionId, Boolean, String> { _, _ -> A_CHANNEL_ID }
        val sut = createNotificationCreator(
            notificationChannels = FakeNotificationChannels(channelIdForMessage = channelIdForMessage),
        )
        val result = sut.createFallbackNotification(
            existingNotification = null,
            notificationAccountParams = aNotificationAccountParams(),
            fallbackNotifiableEvents = listOf(
                aFallbackNotifiableEvent(noisy = false),
                aFallbackNotifiableEvent(eventId = AN_EVENT_ID_2, noisy = true),
            )
        )
        result.commonAssertions(
            expectedCategory = null,
        )
        channelIdForMessage.assertions().isCalledOnce().with(value(A_SESSION_ID), value(true))
    }

    @Test
    fun `test createSimpleEventNotification`() {
        val sut = createNotificationCreator()
        val result = sut.createSimpleEventNotification(
            notificationAccountParams = aNotificationAccountParams(),
            SimpleNotifiableEvent(
                sessionId = A_SESSION_ID,
                roomId = A_ROOM_ID,
                eventId = AN_EVENT_ID,
                editedEventId = null,
                noisy = false,
                title = "title",
                description = "description",
                type = null,
                timestamp = A_FAKE_TIMESTAMP,
                soundName = null,
                canBeReplaced = false,
                isRedacted = false,
                isUpdated = false,
            ),
        )
        result.commonAssertions(
            expectedCategory = null,
        )
    }

    @Test
    fun `test createSimpleEventNotification noisy`() {
        val sut = createNotificationCreator(
            enterpriseService = FakeEnterpriseService(
                getNoisyNotificationChannelIdResult = { null },
            ),
        )
        val result = sut.createSimpleEventNotification(
            notificationAccountParams = aNotificationAccountParams(),
            SimpleNotifiableEvent(
                sessionId = A_SESSION_ID,
                roomId = A_ROOM_ID,
                eventId = AN_EVENT_ID,
                editedEventId = null,
                noisy = true,
                title = "title",
                description = "description",
                type = null,
                timestamp = A_FAKE_TIMESTAMP,
                soundName = null,
                canBeReplaced = false,
                isRedacted = false,
                isUpdated = false,
            ),
        )
        result.commonAssertions(
            expectedCategory = null,
        )
    }

    @Test
    fun `test createRoomInvitationNotification`() {
        val sut = createNotificationCreator()
        val result = sut.createRoomInvitationNotification(
            notificationAccountParams = aNotificationAccountParams(),
            InviteNotifiableEvent(
                sessionId = A_SESSION_ID,
                roomId = A_ROOM_ID,
                eventId = AN_EVENT_ID,
                editedEventId = null,
                noisy = false,
                title = "title",
                description = "description",
                type = null,
                timestamp = A_FAKE_TIMESTAMP,
                soundName = null,
                canBeReplaced = false,
                isRedacted = false,
                isUpdated = false,
                roomName = "roomName",
            ),
        )
        result.commonAssertions(
            expectedCategory = null,
        )
        val actionTitles = result.actions?.map { it.title }
        assertThat(actionTitles).isEqualTo(
            listOfNotNull(
                REJECT_INVITATION_ACTION_TITLE.takeIf { NotificationConfig.SHOW_ACCEPT_AND_DECLINE_INVITE_ACTIONS },
                ACCEPT_INVITATION_ACTION_TITLE.takeIf { NotificationConfig.SHOW_ACCEPT_AND_DECLINE_INVITE_ACTIONS },
            )
        )
    }

    @Test
    fun `test createRoomInvitationNotification noisy`() {
        val sut = createNotificationCreator(
            enterpriseService = FakeEnterpriseService(
                getNoisyNotificationChannelIdResult = { null },
            ),
        )
        val result = sut.createRoomInvitationNotification(
            notificationAccountParams = aNotificationAccountParams(),
            InviteNotifiableEvent(
                sessionId = A_SESSION_ID,
                roomId = A_ROOM_ID,
                eventId = AN_EVENT_ID,
                editedEventId = null,
                noisy = true,
                title = "title",
                description = "description",
                type = null,
                timestamp = A_FAKE_TIMESTAMP,
                soundName = null,
                canBeReplaced = false,
                isRedacted = false,
                isUpdated = false,
                roomName = "roomName",
            ),
        )
        result.commonAssertions(
            expectedCategory = null,
        )
    }

    @Test
    fun `test createSummaryListNotification`() {
        val sut = createNotificationCreator()
        val matrixUser = aMatrixUser()
        val result = sut.createSummaryListNotification(
            notificationAccountParams = aNotificationAccountParams(user = matrixUser),
            compatSummary = "compatSummary",
            noisy = false,
            lastMessageTimestamp = 123_456L,
        )
        result.commonAssertions(
            expectedGroup = matrixUser.userId.value,
        )
    }

    @Test
    fun `test createSummaryListNotification noisy`() {
        val sut = createNotificationCreator(
            enterpriseService = FakeEnterpriseService(
                getNoisyNotificationChannelIdResult = { null },
            ),
        )
        val matrixUser = aMatrixUser()
        val result = sut.createSummaryListNotification(
            notificationAccountParams = aNotificationAccountParams(user = matrixUser),
            compatSummary = "compatSummary",
            noisy = true,
            lastMessageTimestamp = 123_456L,
        )
        result.commonAssertions(
            expectedGroup = matrixUser.userId.value,
        )
    }

    @Test
    fun `test createMessagesListNotification`() = runTest {
        val sut = createNotificationCreator()
        val result = sut.createMessagesListNotification(
            notificationAccountParams = aNotificationAccountParams(),
            roomInfo = RoomEventGroupInfo(
                sessionId = A_SESSION_ID,
                roomId = A_ROOM_ID,
                roomDisplayName = "roomDisplayName",
                hasSmartReplyError = false,
                shouldBing = false,
                customSound = null,
                isUpdated = false,
            ),
            threadId = null,
            largeIcon = null,
            lastMessageTimestamp = 123_456L,
            tickerText = "tickerText",
            existingNotification = null,
            imageLoader = FakeImageLoader(),
            events = listOf(aNotifiableMessageEvent()),
        )
        result.commonAssertions()
        assertThat(result.actions?.map { it.title }).isEqualTo(
            listOfNotNull(
                MARK_AS_READ_ACTION_TITLE.takeIf { NotificationConfig.SHOW_MARK_AS_READ_ACTION },
                QUICK_REPLY_ACTION_TITLE.takeIf { NotificationConfig.SHOW_QUICK_REPLY_ACTION },
            )
        )
    }

    @Test
    fun `test createMessagesListNotification when user cannot send message does not add quick reply action`() = runTest {
        val sut = createNotificationCreator()
        val result = sut.createMessagesListNotification(
            notificationAccountParams = aNotificationAccountParams(),
            roomInfo = RoomEventGroupInfo(
                sessionId = A_SESSION_ID,
                roomId = A_ROOM_ID,
                roomDisplayName = "roomDisplayName",
                canSendMessage = false,
            ),
            threadId = null,
            largeIcon = null,
            lastMessageTimestamp = 123_456L,
            tickerText = "tickerText",
            existingNotification = null,
            imageLoader = FakeImageLoader(),
            events = listOf(aNotifiableMessageEvent(canSendMessage = false)),
        )
        result.commonAssertions()
        assertThat(result.actions?.map { it.title }).isEqualTo(
            listOfNotNull(
                MARK_AS_READ_ACTION_TITLE.takeIf { NotificationConfig.SHOW_MARK_AS_READ_ACTION },
            )
        )
    }

    @Test
    fun `test createMessagesListNotification should bing and thread`() = runTest {
        val sut = createNotificationCreator(
            enterpriseService = FakeEnterpriseService(
                getNoisyNotificationChannelIdResult = { null },
            ),
        )
        val result = sut.createMessagesListNotification(
            notificationAccountParams = aNotificationAccountParams(),
            roomInfo = RoomEventGroupInfo(
                sessionId = A_SESSION_ID,
                roomId = A_ROOM_ID,
                roomDisplayName = "roomDisplayName",
                hasSmartReplyError = false,
                shouldBing = true,
                customSound = null,
                isUpdated = false,
            ),
            threadId = A_THREAD_ID,
            largeIcon = null,
            lastMessageTimestamp = 123_456L,
            tickerText = "tickerText",
            existingNotification = null,
            imageLoader = FakeImageLoader(),
            events = listOf(aNotifiableMessageEvent()),
        )
        result.commonAssertions()
    }

    @Test
    fun `test createMessagesListNotification does not add an event which is already displayed`() = runTest {
        val sut = createNotificationCreator()
        val event = aNotifiableMessageEvent(body = "A message")
        val existingNotification = sut.createRoomNotification(events = listOf(event))
        assertThat(existingNotification.flags and Notification.FLAG_ONLY_ALERT_ONCE).isEqualTo(0)
        val result = sut.createRoomNotification(events = listOf(event), existingNotification = existingNotification)
        assertThat(result.messageTexts()).containsExactly("A message")
        assertThat(result.flags and Notification.FLAG_ONLY_ALERT_ONCE).isNotEqualTo(0)
    }

    @Test
    fun `test createMessagesListNotification adds a new event to the already displayed ones`() = runTest {
        val sut = createNotificationCreator()
        val existingNotification = sut.createRoomNotification(events = listOf(aNotifiableMessageEvent(body = "A message")))
        val result = sut.createRoomNotification(
            events = listOf(aNotifiableMessageEvent(eventId = AN_EVENT_ID_2, body = "Another message")),
            existingNotification = existingNotification,
        )
        assertThat(result.messageTexts()).containsExactly("A message", "Another message").inOrder()
    }

    @Test
    fun `test createMessagesListNotification adds the smart reply error of an already displayed event`() = runTest {
        val sut = createNotificationCreator()
        val event = aNotifiableMessageEvent(body = "A message").copy(outGoingMessage = true)
        val existingNotification = sut.createRoomNotification(events = listOf(event))
        val result = sut.createRoomNotification(
            events = listOf(event.copy(outGoingMessageFailed = true)),
            existingNotification = existingNotification,
        )
        assertThat(result.messageTexts()).containsExactly("A message", "test").inOrder()
    }

    @Test
    fun `test createMessagesListNotification does not add an image and its caption twice`() = runTest {
        val sut = createNotificationCreator()
        val event = aNotifiableMessageEvent(body = "A caption").copy(
            imageUriString = "aUri",
            imageMimeType = "image/jpeg",
        )
        val existingNotification = sut.createRoomNotification(events = listOf(event))
        assertThat(existingNotification.messageTexts()).containsExactly("test", "A caption").inOrder()
        val result = sut.createRoomNotification(events = listOf(event), existingNotification = existingNotification)
        assertThat(result.messageTexts()).containsExactly("test", "A caption").inOrder()
    }

    @Test
    fun `test createMessagesListNotification applies successive edits to a displayed message`() = runTest {
        val sut = createNotificationCreator()
        val original = aNotifiableMessageEvent(eventId = AN_EVENT_ID, body = "A message")
        val existingNotification = sut.createRoomNotification(events = listOf(original))
        val firstEdit = sut.createRoomNotification(
            events = listOf(anEdit(of = original, eventId = AN_EVENT_ID_2, body = "An edited message")),
            existingNotification = existingNotification,
        )
        assertThat(firstEdit.messageTexts()).containsExactly("An edited message")
        // The edited message keeps the id of the original event, so it can be edited again
        val secondEdit = sut.createRoomNotification(
            events = listOf(anEdit(of = original, eventId = EventId("\$anotherEdit"), body = "Edited twice")),
            existingNotification = firstEdit,
        )
        assertThat(secondEdit.messageTexts()).containsExactly("Edited twice")
        // And the original event is not added again
        val originalAgain = sut.createRoomNotification(events = listOf(original), existingNotification = secondEdit)
        assertThat(originalAgain.messageTexts()).containsExactly("Edited twice")
    }

    @Test
    fun `test createMessagesListNotification applies an edit received with its original event`() = runTest {
        val sut = createNotificationCreator()
        val original = aNotifiableMessageEvent(eventId = AN_EVENT_ID, body = "A message")
        val result = sut.createRoomNotification(
            events = listOf(original, anEdit(of = original, eventId = AN_EVENT_ID_2, body = "An edited message")),
        )
        assertThat(result.messageTexts()).containsExactly("An edited message")
    }

    @Test
    fun `test createMessagesListNotification ignores an edit of a message which is not displayed`() = runTest {
        val sut = createNotificationCreator()
        val existingNotification = sut.createRoomNotification(events = listOf(aNotifiableMessageEvent(eventId = AN_EVENT_ID, body = "A message")))
        val result = sut.createRoomNotification(
            events = listOf(anEdit(of = aNotifiableMessageEvent(eventId = EventId("\$notDisplayed")), eventId = AN_EVENT_ID_2, body = "Edited")),
            existingNotification = existingNotification,
        )
        assertThat(result.messageTexts()).containsExactly("A message")
    }

    @Test
    fun `test createMessagesListNotification edits the caption of a displayed image and keeps the image`() = runTest {
        val sut = createNotificationCreator()
        val original = aNotifiableMessageEvent(eventId = AN_EVENT_ID, body = "A caption").copy(
            imageUriString = "aUri",
            imageMimeType = "image/jpeg",
        )
        val existingNotification = sut.createRoomNotification(events = listOf(original))
        val result = sut.createRoomNotification(
            events = listOf(anEdit(of = original, eventId = AN_EVENT_ID_2, body = "An edited caption")),
            existingNotification = existingNotification,
        )
        assertThat(result.messageTexts()).containsExactly("test", "An edited caption").inOrder()
        val messages = checkNotNull(NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(result)).messages
        assertThat(messages.first().dataUri).isNotNull()
    }

    @Test
    fun `test createMessagesListNotification for a room not joined by another account is a conversation without account info`() = runTest {
        val sut = createNotificationCreator()
        val result = sut.createRoomNotification(
            events = listOf(aNotifiableMessageEvent()),
            // Several accounts are signed in, but the room is only joined by one of them
            notificationAccountParams = aNotificationAccountParams(showSessionId = true),
            showSessionId = false,
        )
        assertThat(NotificationCompat.getShortcutId(result)).isEqualTo(createShortcutId(A_SESSION_ID, A_ROOM_ID))
        assertThat(result.subText()).isNull()
        assertThat(result.conversationTitle()).isEqualTo("roomDisplayName")
    }

    @Test
    fun `test createMessagesListNotification for a room joined by another account is not a conversation and shows the account info`() = runTest {
        val sut = createNotificationCreator()
        val result = sut.createRoomNotification(
            events = listOf(aNotifiableMessageEvent()),
            notificationAccountParams = aNotificationAccountParams(showSessionId = true),
            showSessionId = true,
        )
        assertThat(NotificationCompat.getShortcutId(result)).isNull()
        assertThat(result.subText()).isEqualTo(A_SESSION_ID.value)
        assertThat(result.conversationTitle()).isEqualTo("${A_SESSION_ID.value} · roomDisplayName")
    }

    @Test
    fun `test createMessagesListNotification updates the account info of an existing notification`() = runTest {
        val sut = createNotificationCreator()
        val existingNotification = sut.createRoomNotification(
            events = listOf(aNotifiableMessageEvent(body = "A message")),
            showSessionId = false,
        )
        val sharedResult = sut.createRoomNotification(
            events = listOf(aNotifiableMessageEvent(eventId = AN_EVENT_ID_2, body = "Another message")),
            existingNotification = existingNotification,
            showSessionId = true,
        )
        assertThat(NotificationCompat.getShortcutId(sharedResult)).isNull()
        assertThat(sharedResult.subText()).isEqualTo(A_SESSION_ID.value)
        assertThat(sharedResult.conversationTitle()).isEqualTo("${A_SESSION_ID.value} · roomDisplayName")
        val notSharedResult = sut.createRoomNotification(
            events = listOf(aNotifiableMessageEvent(eventId = AN_EVENT_ID_2, body = "Another message")),
            existingNotification = sharedResult,
            showSessionId = false,
        )
        assertThat(NotificationCompat.getShortcutId(notSharedResult)).isEqualTo(createShortcutId(A_SESSION_ID, A_ROOM_ID))
        assertThat(notSharedResult.subText()).isNull()
        assertThat(notSharedResult.conversationTitle()).isEqualTo("roomDisplayName")
    }

    private suspend fun NotificationCreator.createRoomNotification(
        events: List<NotifiableMessageEvent>,
        existingNotification: Notification? = null,
        notificationAccountParams: NotificationAccountParams = aNotificationAccountParams(),
        showSessionId: Boolean = false,
    ) = createMessagesListNotification(
        notificationAccountParams = notificationAccountParams,
        roomInfo = RoomEventGroupInfo(
            sessionId = A_SESSION_ID,
            roomId = A_ROOM_ID,
            roomDisplayName = "roomDisplayName",
            hasSmartReplyError = false,
            shouldBing = false,
            customSound = null,
            isUpdated = false,
            showSessionId = showSessionId,
        ),
        threadId = null,
        largeIcon = null,
        lastMessageTimestamp = 123_456L,
        tickerText = "tickerText",
        existingNotification = existingNotification,
        imageLoader = FakeImageLoader(),
        events = events,
    )

    private fun anEdit(of: NotifiableMessageEvent, eventId: EventId, body: String) = of.copy(
        eventId = eventId,
        editedEventId = of.eventId,
        body = body,
        imageUriString = null,
        imageMimeType = null,
    )

    private fun Notification.conversationTitle(): String? =
        NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(this)?.conversationTitle?.toString()

    private fun Notification.subText(): String? = extras.getCharSequence(NotificationCompat.EXTRA_SUB_TEXT)?.toString()

    private fun Notification.messageTexts(): List<String?> {
        val messagingStyle = checkNotNull(NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(this))
        return messagingStyle.messages.map { it.text?.toString() }
    }

    private fun Notification.commonAssertions(
        expectedGroup: String? = aMatrixUser().userId.value,
        expectedCategory: String? = NotificationCompat.CATEGORY_MESSAGE,
    ) {
        assertThat(contentIntent).isNotNull()
        assertThat(group).isEqualTo(expectedGroup)
        assertThat(category).isEqualTo(expectedCategory)
    }
}

private const val A_CHANNEL_ID = "aChannelId"

const val MARK_AS_READ_ACTION_TITLE = "MarkAsReadAction"
const val QUICK_REPLY_ACTION_TITLE = "QuickReplyAction"
const val ACCEPT_INVITATION_ACTION_TITLE = "AcceptInvitationAction"
const val REJECT_INVITATION_ACTION_TITLE = "RejectInvitationAction"

fun createNotificationCreator(
    context: Context = RuntimeEnvironment.getApplication(),
    buildMeta: BuildMeta = aBuildMeta(),
    enterpriseService: EnterpriseService = FakeEnterpriseService(),
    notificationChannels: NotificationChannels = createNotificationChannels(enterpriseService),
    bitmapLoader: NotificationBitmapLoader = DefaultNotificationBitmapLoader(
        context = context,
        sdkIntProvider = FakeBuildVersionSdkIntProvider(Build.VERSION_CODES.R),
        initialsAvatarBitmapGenerator = FakeInitialsAvatarBitmapGenerator(),
    ),
): NotificationCreator {
    return DefaultNotificationCreator(
        context = context,
        notificationChannels = notificationChannels,
        stringProvider = FakeStringProvider("test"),
        buildMeta = buildMeta,
        pendingIntentFactory = PendingIntentFactory(
            context,
            FakeIntentProvider(),
            FakeSystemClock(),
            NotificationActionIds(buildMeta),
        ),
        markAsReadActionFactory = MarkAsReadActionFactory(
            context = context,
            actionIds = NotificationActionIds(buildMeta),
            stringProvider = FakeStringProvider(MARK_AS_READ_ACTION_TITLE),
            clock = FakeSystemClock(),
        ),
        quickReplyActionFactory = QuickReplyActionFactory(
            context = context,
            actionIds = NotificationActionIds(buildMeta),
            stringProvider = FakeStringProvider(QUICK_REPLY_ACTION_TITLE),
            clock = FakeSystemClock(),
        ),
        bitmapLoader = bitmapLoader,
        acceptInvitationActionFactory = AcceptInvitationActionFactory(
            context = context,
            actionIds = NotificationActionIds(buildMeta),
            stringProvider = FakeStringProvider(ACCEPT_INVITATION_ACTION_TITLE),
            clock = FakeSystemClock(),
        ),
        rejectInvitationActionFactory = RejectInvitationActionFactory(
            context = context,
            actionIds = NotificationActionIds(buildMeta),
            stringProvider = FakeStringProvider(REJECT_INVITATION_ACTION_TITLE),
            clock = FakeSystemClock(),
        ),
    )
}

fun createNotificationChannels(
    enterpriseService: EnterpriseService = FakeEnterpriseService(),
): NotificationChannels {
    val context = RuntimeEnvironment.getApplication()
    val notificationManagerCompat = NotificationManagerCompat.from(context)
    return DefaultNotificationChannels(
        notificationManager = notificationManagerCompat,
        stringProvider = FakeStringProvider(""),
        context = context,
        enterpriseService = enterpriseService,
        appPreferencesStore = io.element.android.libraries.preferences.test.InMemoryAppPreferencesStore(),
        coroutineDispatchers = CoroutineDispatchers.Default,
    )
}
