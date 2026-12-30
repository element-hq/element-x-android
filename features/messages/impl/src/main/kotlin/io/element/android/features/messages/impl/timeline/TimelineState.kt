/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2022-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.timeline

import androidx.compose.runtime.Immutable
import io.element.android.features.messages.impl.crypto.sendfailure.resolve.ResolveVerifiedUserSendFailureState
import io.element.android.features.messages.impl.timeline.components.MessageShieldData
import io.element.android.features.messages.impl.timeline.model.NewEventState
import io.element.android.features.messages.impl.timeline.model.TimelineItem
import io.element.android.features.messages.impl.timeline.sendfailure.SendFailureDialogState
import io.element.android.features.messages.impl.typing.TypingNotificationState
import io.element.android.features.roomcall.api.RoomCallState
import io.element.android.libraries.matrix.api.core.EventId
import io.element.android.libraries.matrix.api.core.UniqueId
import io.element.android.libraries.matrix.api.core.UserId
import io.element.android.libraries.matrix.api.room.tombstone.PredecessorRoom
import io.element.android.libraries.matrix.api.timeline.Timeline
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlin.time.Duration

data class TimelineState(
    val timelineItems: ImmutableList<TimelineItem>,
    val timelineRoomInfo: TimelineRoomInfo,
    val timelineMode: Timeline.Mode,
    val newEventState: NewEventState,
    val isLive: Boolean,
    val focusRequestState: FocusRequestState,
    // If not null, the voice message which has just been auto-played, to scroll to it if needed
    val autoPlayedEventId: EventId?,
    // If not null, info will be rendered in a dialog
    val messageShieldDialogData: MessageShieldData?,
    val resolveVerifiedUserSendFailureState: ResolveVerifiedUserSendFailureState,
    val sendFailureDialogState: SendFailureDialogState,
    val displayThreadSummaries: Boolean,
    val displayJumpToUnread: Boolean,
    val jumpToUnread: JumpToUnreadState,
    val selectionState: SelectionState,
    // When true, formatted message bodies are rendered with the native Compose renderer.
    val useNewTimelineEventRenderer: Boolean,
    // Multiplier applied to the timeline text. 1f is the regular app size.
    val timelineFontScale: Float,
    val areTimelineAnimationsEnabled: Boolean,
    val eventSink: (TimelineEvent) -> Unit,
) {
    private val lastTimelineEvent = timelineItems.firstOrNull { it is TimelineItem.Event } as? TimelineItem.Event
    val hasAnyEvent = lastTimelineEvent != null
    val focusedEventId = focusRequestState.eventId()

    fun isLastOutgoingMessage(uniqueId: UniqueId): Boolean {
        return isLive && lastTimelineEvent != null && lastTimelineEvent.isMine && lastTimelineEvent.id == uniqueId
    }
}

@Immutable
sealed interface FocusRequestState {
    data object None : FocusRequestState
    data class Requested(val eventId: EventId, val debounce: Duration) : FocusRequestState
    data class Loading(val eventId: EventId) : FocusRequestState
    data class Success(
        val eventId: EventId,
        val index: Int = -1,
        // This is used to know if the event has been rendered yet.
        val rendered: Boolean = false,
    ) : FocusRequestState {
        val isIndexed
            get() = index != -1
    }

    data class Failure(val throwable: Throwable) : FocusRequestState

    fun eventId(): EventId? {
        return when (this) {
            is Requested -> eventId
            is Loading -> eventId
            is Success -> eventId
            None,
            is Failure -> null
        }
    }
}

data class TimelineRoomInfo(
    val currentUserId: UserId,
    val isDm: Boolean,
    val renderReadReceipts: Boolean,
    val name: String?,
    val userHasPermissionToSendMessage: Boolean,
    val userHasPermissionToSendReaction: Boolean,
    val roomCallState: RoomCallState,
    val pinnedEventIds: ImmutableList<EventId>,
    val typingNotificationState: TypingNotificationState,
    val predecessorRoom: PredecessorRoom?,
)

/**
 * Whether the jump-to-unread FAB should be shown, and if so, how tapping it
 * should bring the user to the read marker.
 */
@Immutable
sealed interface JumpToUnreadState {
    data object Hidden : JumpToUnreadState

    /** The read marker is materialised at [index] in the loaded timeline — smooth scroll to it. */
    data class InWindow(val index: Int) : JumpToUnreadState

    /** The read marker event is older than the loaded window — load it via focused-event navigation. */
    data class OutOfWindow(val eventId: EventId) : JumpToUnreadState
}

val TimelineState.isSelectionModeActive: Boolean
    get() = selectionState is SelectionState.Active

val TimelineState.selectedCount: Int
    get() = (selectionState as? SelectionState.Active)?.selectedEventIds?.size ?: 0

fun TimelineState.isSelected(item: TimelineItem): Boolean {
    val selection = selectionState as? SelectionState.Active ?: return false
    return when (item) {
        is TimelineItem.Event -> selection.selectedEventIds.contains(item.eventId)
        is TimelineItem.Virtual,
        is TimelineItem.GroupedEvents -> false
    }
}

/**
 * Whether [item] can be selected right now: selection mode must be active, and the action it was entered for must accept this event.
 */
fun TimelineState.canSelect(item: TimelineItem): Boolean {
    val selection = selectionState as? SelectionState.Active ?: return false
    return when (item) {
        is TimelineItem.Event -> selection.action.canApplyTo(item)
        is TimelineItem.Virtual,
        is TimelineItem.GroupedEvents -> false
    }
}

/**
 * The selected event ids, sorted from the oldest to the most recent one, as they appear in the timeline.
 * The selection itself is stored as a set, in the order the events were tapped, which is not necessarily the order they must be acted on.
 */
fun TimelineState.selectedEventIdsInTimelineOrder(): ImmutableList<EventId> {
    val selectedEventIds = (selectionState as? SelectionState.Active)?.selectedEventIds ?: return persistentListOf()
    return timelineItems
        .filterIsInstance<TimelineItem.Event>()
        .mapNotNull { it.eventId }
        .filter { it in selectedEventIds }
        // Most recent item is first in the timeline, so reverse the result.
        .reversed()
        .toImmutableList()
}
