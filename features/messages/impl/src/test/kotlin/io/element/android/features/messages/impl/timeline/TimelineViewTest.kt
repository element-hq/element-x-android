/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2024, 2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

@file:OptIn(ExperimentalTestApi::class)

package io.element.android.features.messages.impl.timeline

import androidx.activity.ComponentActivity
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.element.android.features.messages.impl.timeline.components.MessageShieldData
import io.element.android.features.messages.impl.timeline.components.aCriticalShield
import io.element.android.features.messages.impl.timeline.model.NewEventState
import io.element.android.features.messages.impl.timeline.model.TimelineItem
import io.element.android.features.messages.impl.timeline.model.event.aTimelineItemTextContent
import io.element.android.features.messages.impl.timeline.model.event.aTimelineItemUnknownContent
import io.element.android.features.messages.impl.timeline.model.virtual.TimelineItemLastForwardIndicatorModel
import io.element.android.features.messages.impl.timeline.model.virtual.TimelineItemLoadingIndicatorModel
import io.element.android.features.messages.impl.timeline.model.virtual.TimelineItemTypingNotificationModel
import io.element.android.features.messages.impl.timeline.protection.TimelineProtectionState
import io.element.android.features.messages.impl.timeline.protection.aTimelineProtectionState
import io.element.android.libraries.matrix.api.core.EventId
import io.element.android.libraries.matrix.api.core.UniqueId
import io.element.android.libraries.matrix.api.timeline.Timeline
import io.element.android.libraries.matrix.api.timeline.item.event.LocalEventSendState
import io.element.android.libraries.matrix.api.timeline.item.event.MessageContent
import io.element.android.libraries.matrix.api.timeline.item.event.MessageShield
import io.element.android.libraries.matrix.api.timeline.item.event.TextMessageType
import io.element.android.libraries.matrix.api.user.MatrixUser
import io.element.android.libraries.matrix.test.AN_EVENT_ID
import io.element.android.libraries.matrix.test.A_USER_ID
import io.element.android.libraries.matrix.ui.messages.reply.InReplyToDetails
import io.element.android.libraries.matrix.ui.messages.reply.aProfileDetailsReady
import io.element.android.libraries.testtags.TestTags
import io.element.android.libraries.ui.strings.CommonStrings
import io.element.android.tests.testutils.EnsureNeverCalledWithParam
import io.element.android.tests.testutils.EnsureNeverCalledWithTwoParams
import io.element.android.tests.testutils.EventsRecorder
import io.element.android.tests.testutils.FakeLifecycleOwner
import io.element.android.tests.testutils.clickOn
import io.element.android.tests.testutils.robolectric.RobolectricTest
import io.element.android.tests.testutils.setSafeContent
import io.element.android.wysiwyg.link.Link
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import org.junit.Ignore
import org.junit.Test

class TimelineViewTest : RobolectricTest() {
    @Test
    fun `reaching the end of the timeline with more events to load emits a LoadMore event`() = runAndroidComposeUiTest {
        val eventsRecorder = EventsRecorder<TimelineEvent>()
        setTimelineView(
            state = aTimelineState(
                timelineItems = persistentListOf<TimelineItem>(
                    TimelineItem.Virtual(
                        id = UniqueId("backward_pagination"),
                        model = TimelineItemLoadingIndicatorModel(Timeline.PaginationDirection.BACKWARDS, 0)
                    ),
                ),
                eventSink = eventsRecorder,
            ),
        )
        eventsRecorder.assertSingle(TimelineEvent.LoadMore(Timeline.PaginationDirection.BACKWARDS))
    }

    @Test
    fun `reaching the end of the timeline does not send a LoadMore event`() = runAndroidComposeUiTest {
        val eventsRecorder = EventsRecorder<TimelineEvent>()
        setTimelineView(
            state = aTimelineState(
                timelineItems = persistentListOf(aTimelineItemEvent(content = aTimelineItemTextContent())),
                eventSink = eventsRecorder,
            ),
        )
        eventsRecorder.assertSingle(TimelineEvent.OnScrollFinished(firstIndex = 0))
    }

    @Test
    fun `scroll to bottom on live timeline does not emit the Event`() = runAndroidComposeUiTest {
        val eventsRecorder = EventsRecorder<TimelineEvent>()
        setTimelineView(
            state = aTimelineState(
                timelineItems = persistentListOf(aTimelineItemEvent(content = aTimelineItemTextContent())),
                isLive = true,
                eventSink = eventsRecorder,
            ),
            forceJumpToBottomVisibility = true,
        )

        eventsRecorder.assertSingle(TimelineEvent.OnScrollFinished(firstIndex = 0))
        eventsRecorder.clear()

        val contentDescription = activity!!.getString(CommonStrings.a11y_jump_to_bottom)
        onNodeWithContentDescription(contentDescription).performClick()
    }

    @Test
    fun `scroll to bottom on detached timeline emits the expected Event`() = runAndroidComposeUiTest {
        val eventsRecorder = EventsRecorder<TimelineEvent>()
        setTimelineView(
            state = aTimelineState(
                timelineItems = persistentListOf(aTimelineItemEvent(content = aTimelineItemTextContent())),
                isLive = false,
                eventSink = eventsRecorder,
            ),
        )

        eventsRecorder.assertSingle(TimelineEvent.OnScrollFinished(firstIndex = 0))
        eventsRecorder.clear()

        val contentDescription = activity!!.getString(CommonStrings.a11y_jump_to_bottom)
        onNodeWithContentDescription(contentDescription).performClick()
        eventsRecorder.assertSingle(TimelineEvent.JumpToLive)
    }

    @Test
    fun `an empty timeline triggers a prefetch`() = runAndroidComposeUiTest {
        val eventsRecorder = EventsRecorder<TimelineEvent>()
        setTimelineView(
            state = aTimelineState(
                timelineItems = persistentListOf(),
                eventSink = eventsRecorder,
            ),
        )

        eventsRecorder.assertSingle(TimelineEvent.LoadMore(Timeline.PaginationDirection.BACKWARDS))
    }

    @Test
    fun `show shield dialog`() = runAndroidComposeUiTest {
        val eventsRecorder = EventsRecorder<TimelineEvent>()
        setTimelineView(
            state = aTimelineState(
                timelineItems = persistentListOf<TimelineItem>(
                    aTimelineItemEvent(
                        // Do not use a Text because EditorStyledText cannot be used in UI test.
                        content = aTimelineItemTextContent(),
                        messageShield = MessageShield.UnverifiedIdentity(true),
                    ),
                ),
                eventSink = eventsRecorder,
            ),
        )
        val contentDescription = activity!!.getString(CommonStrings.a11y_encryption_details)
        onNodeWithContentDescription(contentDescription).performClick()
        eventsRecorder.assertList(
            listOf(
                TimelineEvent.OnScrollFinished(0),
                TimelineEvent.ShowShieldDialog(MessageShieldData(MessageShield.UnverifiedIdentity(true))),
            )
        )
    }

    @Test
    fun `hide shield dialog`() = runAndroidComposeUiTest {
        val eventsRecorder = EventsRecorder<TimelineEvent>()
        setTimelineView(
            state = aTimelineState(
                timelineItems = persistentListOf(aTimelineItemEvent(content = aTimelineItemTextContent())),
                isLive = false,
                eventSink = eventsRecorder,
                messageShield = aCriticalShield(),
            ),
        )
        eventsRecorder.assertSingle(TimelineEvent.OnScrollFinished(firstIndex = 0))
        eventsRecorder.clear()

        clickOn(CommonStrings.action_ok)
        eventsRecorder.assertSingle(TimelineEvent.HideShieldDialog)
    }

    @Test
    fun `clicking on the send failure indicator emits the expected Event`() = runAndroidComposeUiTest {
        val eventsRecorder = EventsRecorder<TimelineEvent>()
        val timelineItem = aTimelineItemEvent(
            content = aTimelineItemTextContent(),
            sendState = LocalEventSendState.Failed.Unknown("Error", isRecoverable = false),
        )
        setTimelineView(
            state = aTimelineState(
                timelineItems = persistentListOf(timelineItem),
                eventSink = eventsRecorder,
            ),
        )
        eventsRecorder.clear()

        val contentDescription = activity!!.getString(CommonStrings.common_sending_failed)
        onNodeWithContentDescription(contentDescription).performClick()
        eventsRecorder.assertSingle(TimelineEvent.ShowSendFailureDialog(timelineItem))
    }

    @Test
    fun `clicking on the send failure indicator of a verified user failure emits the expected Event`() = runAndroidComposeUiTest {
        val eventsRecorder = EventsRecorder<TimelineEvent>()
        val timelineItem = aTimelineItemEvent(
            content = aTimelineItemTextContent(),
            sendState = LocalEventSendState.Failed.VerifiedUserChangedIdentity(users = listOf(A_USER_ID), isRecoverable = false),
        )
        setTimelineView(
            state = aTimelineState(
                timelineItems = persistentListOf(timelineItem),
                eventSink = eventsRecorder,
            ),
        )
        eventsRecorder.clear()

        val contentDescription = activity!!.getString(CommonStrings.common_sending_failed)
        onNodeWithContentDescription(contentDescription).performClick()
        eventsRecorder.assertSingle(TimelineEvent.ShowSendFailureDialog(timelineItem))
    }

    @Test
    fun `clicking on a reply to a loaded event emits the expected Event`() = runAndroidComposeUiTest {
        val eventsRecorder = EventsRecorder<TimelineEvent>()
        setTimelineView(
            state = aTimelineState(
                timelineItems = persistentListOf(
                    aTimelineItemEvent(
                        content = aTimelineItemTextContent(),
                        inReplyTo = InReplyToDetails.Ready(
                            eventId = AN_EVENT_ID,
                            senderId = A_USER_ID,
                            senderProfile = aProfileDetailsReady(),
                            eventContent = MessageContent(
                                body = "Replied message",
                                inReplyTo = null,
                                isEdited = false,
                                threadInfo = null,
                                type = TextMessageType("Replied message", null),
                            ),
                            textContent = "Replied message",
                        ),
                    ),
                ),
                eventSink = eventsRecorder,
            ),
        )
        eventsRecorder.clear()

        onAllNodesWithText("Replied message").onFirst().performClick()
        eventsRecorder.assertSingle(TimelineEvent.FocusOnEvent(AN_EVENT_ID))
    }

    @Test
    fun `a reply to an event which could not be loaded renders a placeholder and does not emit any Event when clicked`() = runAndroidComposeUiTest {
        val eventsRecorder = EventsRecorder<TimelineEvent>()
        setTimelineView(
            state = aTimelineState(
                timelineItems = persistentListOf(
                    aTimelineItemEvent(
                        content = aTimelineItemTextContent(),
                        inReplyTo = InReplyToDetails.Error(eventId = AN_EVENT_ID, message = "Failed to fetch the event"),
                    ),
                ),
                eventSink = eventsRecorder,
            ),
            onMessageClick = {},
        )
        eventsRecorder.assertSingle(TimelineEvent.OnScrollFinished(firstIndex = 0))
        eventsRecorder.clear()

        onNodeWithText("Failed to fetch the event").assertDoesNotExist()
        onNodeWithText(activity!!.getString(CommonStrings.error_message_not_found)).assertIsDisplayed().performClick()
        eventsRecorder.assertEmpty()
    }

    @Test
    fun `when sending a message while the newest item is not fully visible, it scrolls to it and reports it`() = runAndroidComposeUiTest {
        val eventsRecorder = EventsRecorder<TimelineEvent>()
        val items = List<TimelineItem>(20) {
            aTimelineItemEvent(
                eventId = EventId("\$event_$it"),
                content = aTimelineItemTextContent(body = "Message $it"),
            )
        }.toImmutableList()
        var state by mutableStateOf(aTimelineState(timelineItems = items, eventSink = eventsRecorder, focusedEventIndex = -1))
        // The newest item is the first visible one, but it's scrolled a bit
        val lazyListState = LazyListState(firstVisibleItemIndex = 0, firstVisibleItemScrollOffset = 10)
        setSafeContent(clearAndroidUiDispatcher = true) {
            TimelineView(
                state = state,
                timelineProtectionState = aTimelineProtectionState(),
                onUserDataClick = {},
                onLinkClick = {},
                onContentClick = {},
                onMessageLongClick = {},
                onSwipeToReply = {},
                onReactionClick = { _, _ -> },
                onReactionLongClick = { _, _ -> },
                onMoreReactionsClick = {},
                onReadReceiptClick = {},
                onGalleryItemClick = { _, _ -> },
                onJoinCallClick = {},
                lazyListState = lazyListState,
            )
        }
        waitForIdle()
        assertThat(lazyListState.firstVisibleItemIndex).isEqualTo(0)
        assertThat(lazyListState.firstVisibleItemScrollOffset).isEqualTo(10)
        eventsRecorder.clear()

        state = state.copy(newEventState = NewEventState.FromMe)
        waitForIdle()

        assertThat(lazyListState.firstVisibleItemScrollOffset).isEqualTo(0)
        eventsRecorder.assertSingle(TimelineEvent.OnScrollFinished(firstIndex = 0))
    }

    @Test
    fun `when a message from another user arrives while the screen is stopped, it is reported as read only once started again`() = runAndroidComposeUiTest {
        // Only the scroll reports matter here: OnScrollFinished at index 0 is what makes the presenter mark the room as read
        val scrollReports = mutableListOf<TimelineEvent.OnScrollFinished>()
        val items = List<TimelineItem>(3) {
            aTimelineItemEvent(
                eventId = EventId("\$event_$it"),
                content = aTimelineItemTextContent(body = "Message $it"),
            )
        }.toImmutableList()
        var state by mutableStateOf(
            aTimelineState(
                timelineItems = items,
                eventSink = { if (it is TimelineEvent.OnScrollFinished) scrollReports.add(it) },
                focusedEventIndex = -1,
            )
        )
        val lifecycleOwner = FakeLifecycleOwner(Lifecycle.State.RESUMED)
        setSafeContent(clearAndroidUiDispatcher = true) {
            CompositionLocalProvider(LocalLifecycleOwner provides lifecycleOwner) {
                TimelineView(
                    state = state,
                    timelineProtectionState = aTimelineProtectionState(),
                    onUserDataClick = {},
                    onLinkClick = {},
                    onContentClick = {},
                    onMessageLongClick = {},
                    onSwipeToReply = {},
                    onReactionClick = { _, _ -> },
                    onReactionLongClick = { _, _ -> },
                    onMoreReactionsClick = {},
                    onReadReceiptClick = {},
                    onGalleryItemClick = { _, _ -> },
                    onJoinCallClick = {},
                )
            }
        }
        waitForIdle()
        scrollReports.clear()

        // The user locks the phone with the room open at the bottom of the timeline, then a message from another user arrives
        lifecycleOwner.givenState(Lifecycle.State.CREATED)
        val newMessage = aTimelineItemEvent(eventId = EventId("\$new_event"), content = aTimelineItemTextContent(body = "New message"))
        state = state.copy(
            timelineItems = (listOf(newMessage) + items).toImmutableList(),
            newEventState = NewEventState.FromOther,
        )
        waitForIdle()

        // Nobody has seen the new message, so the presenter must not be told to send a read receipt for it
        assertThat(scrollReports).isEmpty()

        // The user unlocks the phone: the new message is now visible, so it can be reported as read
        lifecycleOwner.givenState(Lifecycle.State.RESUMED)
        waitForIdle()
        assertThat(scrollReports).isNotEmpty()
        assertThat(scrollReports.all { it.firstIndex == 0 }).isTrue()
    }

    @Test
    fun `when a message arrives while only the send state of the newest message is hidden, the previous messages only move up`() =
        runAndroidComposeUiTest {
            assertNewMessageArrivesSmoothlyWhileScrolledBy(offset = 10)
        }

    @Test
    fun `when a message arrives while part of the newest message is hidden, the previous messages only move up`() = runAndroidComposeUiTest {
        assertNewMessageArrivesSmoothlyWhileScrolledBy(offset = 60)
    }

    @Test
    fun `when items are paginated forwards while the bottom of a focused timeline is displayed, they don't trigger another pagination`() =
        runAndroidComposeUiTest {
            fun lastForwardIndicator(event: TimelineItem) = TimelineItem.Virtual(
                id = UniqueId("last_forward_indicator_${event.identifier()}"),
                model = TimelineItemLastForwardIndicatorModel,
            )

            // Identified by the newest event, like `withVirtualItemIdsBasedOnContent` does
            fun forwardLoadingIndicator(newestEvent: TimelineItem, timestamp: Long) = TimelineItem.Virtual(
                id = UniqueId("ForwardLoadingIndicator_${newestEvent.identifier()}"),
                model = TimelineItemLoadingIndicatorModel(Timeline.PaginationDirection.FORWARDS, timestamp),
            )
            fun events(prefix: String) = List(10) {
                aTimelineItemEvent(eventId = EventId("\$${prefix}_$it"), content = aTimelineItemTextContent(body = "$prefix $it"))
            }
            var forwardPaginations = 0
            // A timeline focused on an event, scrolled to its bottom: the forward loading indicator is displayed
            val firstPage = events("first")
            var state by mutableStateOf(
                aTimelineState(
                    timelineItems = (
                        listOf(lastForwardIndicator(firstPage.first()), forwardLoadingIndicator(firstPage.first(), timestamp = 1)) + firstPage
                        ).toImmutableList(),
                    isLive = false,
                    focusedEventIndex = -1,
                    areTimelineAnimationsEnabled = true,
                    eventSink = { event -> if (event == TimelineEvent.LoadMore(Timeline.PaginationDirection.FORWARDS)) forwardPaginations++ },
                )
            )
            val lazyListState = LazyListState()
            setSafeContent(clearAndroidUiDispatcher = true) {
                TimelineView(
                    state = state,
                    timelineProtectionState = aTimelineProtectionState(),
                    onUserDataClick = {},
                    onLinkClick = {},
                    onContentClick = {},
                    onMessageLongClick = {},
                    onSwipeToReply = {},
                    onReactionClick = { _, _ -> },
                    onReactionLongClick = { _, _ -> },
                    onMoreReactionsClick = {},
                    onReadReceiptClick = {},
                    onGalleryItemClick = { _, _ -> },
                    onJoinCallClick = {},
                    lazyListState = lazyListState,
                )
            }
            waitForIdle()
            assertThat(forwardPaginations).isEqualTo(1)

            // The next page is loaded below the previous one, with a new forward loading indicator
            val secondPage = events("second")
            state = state.copy(
                timelineItems = (
                    listOf(lastForwardIndicator(secondPage.first()), forwardLoadingIndicator(secondPage.first(), timestamp = 2)) +
                        secondPage +
                        lastForwardIndicator(firstPage.first()) +
                        firstPage
                    ).toImmutableList(),
            )
            waitForIdle()
            // The new items are below the ones which were displayed, so the forward loading indicator is out of the screen until the user scrolls
            val newForwardLoadingIndicator = forwardLoadingIndicator(secondPage.first(), timestamp = 2)
            assertThat(lazyListState.layoutInfo.visibleItemsInfo.map { it.key }).doesNotContain(newForwardLoadingIndicator.id)
            assertThat(forwardPaginations).isEqualTo(1)
        }

    private fun AndroidComposeUiTest<ComponentActivity>.assertNewMessageArrivesSmoothlyWhileScrolledBy(offset: Int) {
        // A live timeline, with the messages sent by the current user, and the typing notification as the first item
        val typingNotification = TimelineItem.Virtual(UniqueId("TypingNotification"), TimelineItemTypingNotificationModel)
        val messages = List(20) {
            aTimelineItemEvent(
                eventId = EventId("\$event_$it"),
                content = aTimelineItemTextContent(body = "Message $it"),
                isMine = true,
                sendState = LocalEventSendState.Sent(EventId("\$event_$it")),
            )
        }
        var state by mutableStateOf(
            aTimelineState(
                timelineItems = (listOf(typingNotification) + messages).toImmutableList(),
                focusedEventIndex = -1,
                areTimelineAnimationsEnabled = true,
            )
        )
        // The typing notification is empty, so the first visible item is the newest message
        val lazyListState = LazyListState(firstVisibleItemIndex = 1, firstVisibleItemScrollOffset = offset)
        setSafeContent(clearAndroidUiDispatcher = true) {
            TimelineView(
                state = state,
                timelineProtectionState = aTimelineProtectionState(),
                onUserDataClick = {},
                onLinkClick = {},
                onContentClick = {},
                onMessageLongClick = {},
                onSwipeToReply = {},
                onReactionClick = { _, _ -> },
                onReactionLongClick = { _, _ -> },
                onMoreReactionsClick = {},
                onReadReceiptClick = {},
                onGalleryItemClick = { _, _ -> },
                onJoinCallClick = {},
                lazyListState = lazyListState,
            )
        }
        waitForIdle()
        // The messages of the current user are on the end side, the new one, from another user, will be on the start side
        val screenCenter = onRoot().fetchSemanticsNode().boundsInRoot.center.x
        fun newestMessageOfCurrentUserTop() = onAllNodesWithTag(TestTags.messageBubble.value, useUnmergedTree = true)
            .fetchSemanticsNodes()
            .map { it.boundsInRoot }
            .filter { it.center.x > screenCenter }
            .maxBy { it.bottom }
            .top

        val newMessage = aTimelineItemEvent(eventId = EventId("\$new_event"), content = aTimelineItemTextContent(body = "New message"))
        mainClock.autoAdvance = false
        state = state.copy(
            timelineItems = (listOf(typingNotification, newMessage) + messages).toImmutableList(),
            newEventState = NewEventState.FromOther,
        )
        while (lazyListState.layoutInfo.totalItemsCount == messages.size + 1) {
            mainClock.advanceTimeByFrame()
        }
        // The new message is displayed at the bottom, not below the newest message, out of the screen
        assertThat(lazyListState.layoutInfo.visibleItemsInfo.map { it.key }).contains(newMessage.identifier())
        var previousTop = newestMessageOfCurrentUserTop()
        repeat(40) { frame ->
            mainClock.advanceTimeByFrame()
            val top = newestMessageOfCurrentUserTop()
            assertWithMessage("Frame $frame").that(top).isAtMost(previousTop + 1f)
            previousTop = top
        }
        mainClock.autoAdvance = true
        waitForIdle()
        assertThat(lazyListState.firstVisibleItemIndex).isEqualTo(0)
        assertThat(lazyListState.firstVisibleItemScrollOffset).isEqualTo(0)
    }

    @Ignore(
        "performScrollToIndex in compose tests no longer sets LazyListState.isScrollInProgress to true, so the LoadMore event is not emitted." +
            "This needs to be reworked to use a different approach to check the LoadMore event was emitted."
    )
    @Test
    fun `scrolling near to the start of the loaded items triggers a pre-fetch`() = runAndroidComposeUiTest {
        val eventsRecorder = EventsRecorder<TimelineEvent>()
        val items = List<TimelineItem>(200) {
            aTimelineItemEvent(
                eventId = EventId("\$event_$it"),
                content = aTimelineItemUnknownContent(),
            )
        }.toImmutableList()

        setTimelineView(
            state = aTimelineState(
                timelineItems = items,
                eventSink = eventsRecorder,
                focusedEventIndex = -1,
                isLive = false,
            ),
        )

        onNodeWithTag("timeline").performScrollToIndex(180)

        mainClock.advanceTimeBy(1000)

        eventsRecorder.assertList(
            listOf(
                TimelineEvent.OnScrollFinished(firstIndex = 0),
                TimelineEvent.LoadMore(Timeline.PaginationDirection.BACKWARDS),
            )
        )
    }
}

private fun AndroidComposeUiTest<ComponentActivity>.setTimelineView(
    state: TimelineState,
    timelineProtectionState: TimelineProtectionState = aTimelineProtectionState(),
    onUserDataClick: (MatrixUser) -> Unit = EnsureNeverCalledWithParam(),
    onLinkClick: (Link) -> Unit = EnsureNeverCalledWithParam(),
    onMessageClick: (TimelineItem.Event) -> Unit = EnsureNeverCalledWithParam(),
    onMessageLongClick: (TimelineItem.Event) -> Unit = EnsureNeverCalledWithParam(),
    onSwipeToReply: (TimelineItem.Event) -> Unit = EnsureNeverCalledWithParam(),
    onReactionClick: (emoji: String, TimelineItem.Event) -> Unit = EnsureNeverCalledWithTwoParams(),
    onReactionLongClick: (emoji: String, TimelineItem.Event) -> Unit = EnsureNeverCalledWithTwoParams(),
    onMoreReactionsClick: (TimelineItem.Event) -> Unit = EnsureNeverCalledWithParam(),
    onReadReceiptClick: (TimelineItem.Event) -> Unit = EnsureNeverCalledWithParam(),
    onGalleryItemClick: (TimelineItem.Event, Int) -> Unit = EnsureNeverCalledWithTwoParams(),
    forceJumpToBottomVisibility: Boolean = false,
    onJoinCallClick: (isAudioCall: Boolean) -> Unit = EnsureNeverCalledWithParam(),
) {
    setSafeContent(clearAndroidUiDispatcher = true) {
        TimelineView(
            state = state,
            timelineProtectionState = timelineProtectionState,
            onUserDataClick = onUserDataClick,
            onLinkClick = onLinkClick,
            onContentClick = onMessageClick,
            onMessageLongClick = onMessageLongClick,
            onSwipeToReply = onSwipeToReply,
            onReactionClick = onReactionClick,
            onReactionLongClick = onReactionLongClick,
            onMoreReactionsClick = onMoreReactionsClick,
            onReadReceiptClick = onReadReceiptClick,
            onGalleryItemClick = onGalleryItemClick,
            forceJumpToBottomVisibility = forceJumpToBottomVisibility,
            onJoinCallClick = onJoinCallClick,
        )
    }
}
