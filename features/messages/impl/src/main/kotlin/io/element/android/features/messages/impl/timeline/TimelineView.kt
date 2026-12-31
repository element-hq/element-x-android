/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.timeline

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.plus
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyLayoutScrollScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.computedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.rememberNestedScrollInteropConnection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withStarted
import io.element.android.compound.theme.ElementTheme
import io.element.android.compound.tokens.generated.CompoundIcons
import io.element.android.features.messages.impl.crypto.sendfailure.resolve.ResolveVerifiedUserSendFailureView
import io.element.android.features.messages.impl.timeline.components.FloatingDateBadgeOverlay
import io.element.android.features.messages.impl.timeline.components.TimelineItemRow
import io.element.android.features.messages.impl.timeline.components.toText
import io.element.android.features.messages.impl.timeline.di.LocalTimelineItemPresenterFactories
import io.element.android.features.messages.impl.timeline.di.aFakeTimelineItemPresenterFactories
import io.element.android.features.messages.impl.timeline.focus.FocusRequestStateView
import io.element.android.features.messages.impl.timeline.model.NewEventState
import io.element.android.features.messages.impl.timeline.model.TimelineItem
import io.element.android.features.messages.impl.timeline.model.TimelineItemSelectionData
import io.element.android.features.messages.impl.timeline.model.event.TimelineItemEventContent
import io.element.android.features.messages.impl.timeline.model.event.TimelineItemEventContentPreviewParam
import io.element.android.features.messages.impl.timeline.model.event.aTimelineItemTextContent
import io.element.android.features.messages.impl.timeline.model.virtual.TimelineItemTypingNotificationModel
import io.element.android.features.messages.impl.timeline.protection.TimelineProtectionState
import io.element.android.features.messages.impl.timeline.protection.aTimelineProtectionState
import io.element.android.libraries.designsystem.atomic.atoms.UnreadIndicatorAtom
import io.element.android.libraries.designsystem.components.dialogs.AlertDialog
import io.element.android.libraries.designsystem.preview.ElementPreview
import io.element.android.libraries.designsystem.preview.PreviewsDayNight
import io.element.android.libraries.designsystem.theme.components.Icon
import io.element.android.libraries.designsystem.theme.components.Text
import io.element.android.libraries.designsystem.utils.animateScrollToItemCenter
import io.element.android.libraries.matrix.api.core.EventId
import io.element.android.libraries.matrix.api.timeline.Timeline
import io.element.android.libraries.matrix.api.user.MatrixUser
import io.element.android.libraries.testtags.TestTag
import io.element.android.libraries.testtags.TestTags
import io.element.android.libraries.testtags.testTag
import io.element.android.libraries.ui.strings.CommonStrings
import io.element.android.wysiwyg.link.Link
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.launch
import timber.log.Timber
import kotlin.math.abs
import kotlin.time.Duration.Companion.milliseconds

@Composable
fun TimelineView(
    state: TimelineState,
    timelineProtectionState: TimelineProtectionState,
    onUserDataClick: (MatrixUser) -> Unit,
    onLinkClick: (Link) -> Unit,
    onContentClick: (TimelineItem.Event) -> Unit,
    onGalleryItemClick: ((TimelineItem.Event, Int) -> Unit),
    onMessageLongClick: (TimelineItem.Event) -> Unit,
    onSwipeToReply: (TimelineItem.Event) -> Unit,
    onReactionClick: (emoji: String, TimelineItem.Event) -> Unit,
    onReactionLongClick: (emoji: String, TimelineItem.Event) -> Unit,
    onMoreReactionsClick: (TimelineItem.Event) -> Unit,
    onReadReceiptClick: (TimelineItem.Event) -> Unit,
    onJoinCallClick: (isAudioCall: Boolean) -> Unit,
    modifier: Modifier = Modifier,
    lazyListState: LazyListState = rememberLazyListState(),
    forceJumpToBottomVisibility: Boolean = false,
    forceJumpToReadMarkerVisibility: Boolean = false,
    nestedScrollConnection: NestedScrollConnection = rememberNestedScrollInteropConnection(),
    floatingDateTopOffset: Dp = 0.dp,
) {
    fun clearFocusRequestState() {
        state.eventSink(TimelineEvent.ClearFocusRequestState)
    }

    fun onScrollFinishAt(firstVisibleIndex: Int) {
        state.eventSink(TimelineEvent.OnScrollFinished(firstVisibleIndex))
    }

    fun onFocusEventRender() {
        state.eventSink(TimelineEvent.OnFocusEventRender)
    }

    fun onJumpToLive() {
        state.eventSink(TimelineEvent.JumpToLive)
    }

    fun onMarkAllAsRead() {
        state.eventSink(TimelineEvent.MarkAllAsRead)
    }

    fun onFocusOnEvent(eventId: EventId) {
        state.eventSink(TimelineEvent.FocusOnEvent(eventId))
    }

    val view = LocalView.current
    fun inReplyToClick(eventId: EventId) {
        state.eventSink(TimelineEvent.FocusOnEvent(eventId))
    }

    fun onLinkLongClick(link: Link) {
        view.performHapticFeedback(
            HapticFeedbackConstants.LONG_PRESS
        )
        state.eventSink(TimelineEvent.CopyToClipboard(link.url))
    }

    fun prefetchMoreItems() {
        state.eventSink(TimelineEvent.LoadMore(Timeline.PaginationDirection.BACKWARDS))
    }

    val isSelectionModeActive = state.isSelectionModeActive
    // Animate once here (shared by every row) rather than per-row: the value is identical for all
    // rows since it only depends on the timeline-wide selection mode.
    val selectionProgress = animateFloatAsState(
        targetValue = if (isSelectionModeActive) 1f else 0f,
        label = "selectionProgress",
    )
    // Hand the rows a reader rather than the value: they read it when they lay out and draw, so a frame of the animation does not recompose every
    // visible row, and the slide cannot desynchronise from the indicator.
    val selectionProgressProvider = remember(selectionProgress) { { selectionProgress.value } }
    fun onToggleSelection(event: TimelineItem.Event) {
        val eventId = event.eventId ?: return
        state.eventSink(TimelineEvent.ToggleSelection(eventId))
    }

    // Animate alpha when timeline is first displayed, to avoid flashes or glitching when viewing rooms
    AnimatedVisibility(visible = true, enter = fadeIn()) {
        val composeLocalTimelineEventRendererConfig = remember(
            state.useNewTimelineEventRenderer,
            state.timelineRoomInfo.currentUserId,
            state.timelineFontScale,
        ) {
            ComposeLocalTimelineEventRendererConfig(
                isComposeRendererEnabled = state.useNewTimelineEventRenderer,
                currentUserId = state.timelineRoomInfo.currentUserId,
                fontScale = state.timelineFontScale,
            )
        }
        // Must be a composition scope, see [animateTimelineItem]
        val itemAnimationScope = rememberCoroutineScope()
        val timelineItemsInsertions = remember(itemAnimationScope) { TimelineItemsInsertions(itemAnimationScope) }
        val timelineItemResizes = rememberTimelineItemResizes(lazyListState)
        val timelineItemsInsertion = if (state.areTimelineAnimationsEnabled) {
            rememberTimelineItemsInsertion(state.timelineItems, timelineItemsInsertions)
        } else {
            null
        }

        if (timelineItemsInsertion != null) {
            // Runs once per insertion, before the new items are measured
            DisposableEffect(timelineItemsInsertion) {
                lazyListState.keepScrollPositionIfNewestItemIsDisplayed(state.timelineItems, timelineItemsInsertion)
                onDispose {}
            }
        }
        ProvideTimelineEventRendererConfig(composeLocalTimelineEventRendererConfig) {
        Box(modifier) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .nestedScroll(nestedScrollConnection)
                    .then(if (state.areTimelineAnimationsEnabled) Modifier.extendViewportAbove(timelineItemResizes).redrawOnJump(lazyListState) else Modifier)
                    .testTag(TestTags.timeline),
                state = lazyListState,
                reverseLayout = true,
                contentPadding = (
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal).asPaddingValues() +
                        // When the typing notification is the first item, it includes the bottom padding, see [TimelineItemVirtualRow]
                        PaddingValues(top = 64.dp, bottom = if (state.hasTypingNotificationItem()) 0.dp else TIMELINE_BOTTOM_PADDING)
                    ).extendedAbove(timelineItemResizes),
            ) {
                itemsIndexed(
                    items = state.timelineItems,
                    contentType = { _, timelineItem -> timelineItem.contentType() },
                    key = { _, timelineItem -> timelineItem.identifier() },
                ) { index, timelineItem ->
                    TimelineItemRow(
                        modifier = Modifier
                            .then(
                                if (state.areTimelineAnimationsEnabled) {
                                    Modifier.animateTimelineItem(
                                        scope = this,
                                        animationScope = itemAnimationScope,
                                        resizes = timelineItemResizes,
                                        key = timelineItem.identifier(),
                                        index = index,
                                        insertion = timelineItemsInsertion?.takeIf { timelineItem.identifier() in it.keys },
                                    )
                                } else {
                                    Modifier
                                }
                            ),
                        // animateTimelineItem animates the resizes itself
                        animateSizeChanges = !state.areTimelineAnimationsEnabled,
                        timelineItem = timelineItem,
                        timelineMode = state.timelineMode,
                        timelineRoomInfo = state.timelineRoomInfo,
                        timelineProtectionState = timelineProtectionState,
                        isLastOutgoingMessage = state.isLastOutgoingMessage(timelineItem.identifier()),
                        focusedEventId = state.focusedEventId,
                        displayThreadSummaries = state.displayThreadSummaries,
                        selectionData = TimelineItemSelectionData(
                            isSelectionModeActive = isSelectionModeActive,
                            progress = selectionProgressProvider,
                            isSelected = state.isSelected(timelineItem),
                            canBeSelected = state.canSelect(timelineItem),
                        ),
                        onUserDataClick = onUserDataClick,
                        onLinkClick = onLinkClick,
                        onLinkLongClick = ::onLinkLongClick,
                        onContentClick = { event ->
                            if (state.canSelect(event)) onToggleSelection(event) else onContentClick(event)
                        },
                        onGalleryItemClick = onGalleryItemClick,
                        onLongClick = { event ->
                            if (state.canSelect(event)) onToggleSelection(event) else onMessageLongClick(event)
                        },
                        inReplyToClick = ::inReplyToClick,
                        onReactionClick = onReactionClick,
                        onReactionLongClick = onReactionLongClick,
                        onMoreReactionsClick = onMoreReactionsClick,
                        onReadReceiptClick = onReadReceiptClick,
                        onSwipeToReply = onSwipeToReply,
                        onJoinCallClick = onJoinCallClick,
                        eventSink = state.eventSink,
                    )
                }
            }

            FocusRequestStateView(
                focusRequestState = state.focusRequestState,
                onClearFocusRequestState = ::clearFocusRequestState
            )

            TimelinePrefetchingHelper(
                lazyListState = lazyListState,
                prefetch = ::prefetchMoreItems
            )

            PaginateNearLoadingIndicators(
                lazyListState = lazyListState,
                timelineItems = state.timelineItems,
                onPaginate = { direction -> state.eventSink(TimelineEvent.LoadMore(direction)) },
            )

            ScrollToAutoPlayedEventEffect(
                eventId = state.autoPlayedEventId,
                timelineItems = state.timelineItems,
                lazyListState = lazyListState,
                onEventRender = { state.eventSink(TimelineEvent.OnAutoPlayedEventRender) },
            )

            TimelineScrollHelper(
                hasAnyEvent = state.hasAnyEvent,
                lazyListState = lazyListState,
                forceJumpToBottomVisibility = forceJumpToBottomVisibility,
                forceJumpToReadMarkerVisibility = forceJumpToReadMarkerVisibility,
                newEventState = state.newEventState,
                isLive = state.isLive,
                focusRequestState = state.focusRequestState,
                displayJumpToUnread = state.displayJumpToUnread,
                jumpToUnread = state.jumpToUnread,
                areTimelineAnimationsEnabled = state.areTimelineAnimationsEnabled,
                onScrollFinishAt = ::onScrollFinishAt,
                onJumpToLive = ::onJumpToLive,
                onFocusEventRender = ::onFocusEventRender,
                onMarkAllAsRead = ::onMarkAllAsRead,
                onFocusOnEvent = ::onFocusOnEvent,
            )

            FloatingDateBadgeOverlay(
                lazyListState = lazyListState,
                timelineItems = state.timelineItems,
                isLive = state.isLive,
                topOffset = floatingDateTopOffset,
            )
        }
    }
    }

    ResolveVerifiedUserSendFailureView(state = state.resolveVerifiedUserSendFailureState)

    MessageShieldDialog(state)
}

internal val TIMELINE_BOTTOM_PADDING = 8.dp

private fun TimelineState.hasTypingNotificationItem(): Boolean {
    return (timelineItems.firstOrNull() as? TimelineItem.Virtual)?.model is TimelineItemTypingNotificationModel
}

/**
 * When new items are inserted at the bottom of the timeline while its newest item is displayed, even partially, keep the scroll position by index.
 *
 * By default, the scroll position is kept by the key of the first visible item, which is the bottom one: if it's the newest item, because the timeline
 * is scrolled even a bit, the new items are then placed below it, out of the screen. Keeping the position by index places them at the bottom instead,
 * and they slide in like when the timeline is scrolled to the bottom. See [LazyListState.requestScrollToItem].
 */
private fun LazyListState.keepScrollPositionIfNewestItemIsDisplayed(timelineItems: List<TimelineItem>, insertion: TimelineItemsInsertion) {
    if (isScrollInProgress) return
    // The index of the previously newest event, before the items were inserted below it
    val previousNewestEventIndex = timelineItems.indexOfFirst { it !is TimelineItem.Virtual && it.identifier() !in insertion.keys } - insertion.keys.size
    if (firstVisibleItemIndex <= previousNewestEventIndex) {
        // The position doesn't change, so the item animations are kept
        requestScrollToItem(firstVisibleItemIndex, firstVisibleItemScrollOffset)
    }
}

/**
 * Scrolls smoothly to the bottom of the timeline.
 *
 * Unlike [LazyListState.animateScrollToItem], it only dispatches scroll deltas. `animateScrollToItem` stops the item placement animations while it
 * scrolls, and doesn't update their positions: once it's done, the items which are still displayed animate from their position before the scroll.
 */
private suspend fun LazyListState.animateScrollToBottom() {
    // The distance is estimated while the first item isn't displayed, so a few scrolls may be needed
    repeat(MAX_SCROLLS_TO_BOTTOM) {
        if (firstVisibleItemIndex == 0 && firstVisibleItemScrollOffset == 0) return
        scroll {
            val distance = LazyLayoutScrollScope(this@animateScrollToBottom, this).calculateDistanceTo(targetIndex = 0)
            var scrolled = 0f
            try {
                animate(0f, distance.toFloat(), animationSpec = spring(stiffness = Spring.StiffnessMediumLow)) { value, _ ->
                    val delta = value - scrolled
                    val consumed = scrollBy(delta)
                    scrolled += consumed
                    if (abs(consumed - delta) > 0.5f) {
                        // The bottom was reached before the estimated distance
                        throw BottomReachedException()
                    }
                }
            } catch (_: BottomReachedException) {
                // Nothing more to scroll
            }
        }
    }
}

private const val MAX_SCROLLS_TO_BOTTOM = 3

private class BottomReachedException : Exception()

@Composable
private fun MessageShieldDialog(state: TimelineState) {
    val messageShield = state.messageShieldDialogData ?: return
    AlertDialog(
        content = messageShield.toText(),
        onDismiss = { state.eventSink.invoke(TimelineEvent.HideShieldDialog) },
    )
}

@Composable
private fun TimelinePrefetchingHelper(
    lazyListState: LazyListState,
    prefetch: () -> Unit,
) {
    val latestPrefetch by rememberUpdatedState(prefetch)

    LaunchedEffect(Unit) {
        // We're using snapshot flows for these because using `LaunchedEffect` with `derivedState` doesn't seem to be responsive enough
        val firstVisibleItemIndexFlow = snapshotFlow { lazyListState.firstVisibleItemIndex }
        val visibleItemsCountFlow = snapshotFlow { lazyListState.layoutInfo.visibleItemsInfo.size }
        val totalItemsCountFlow = snapshotFlow { lazyListState.layoutInfo.totalItemsCount }
        val isScrollingFlow = snapshotFlow { lazyListState.isScrollInProgress }
            // This value changes too frequently, so we debounce it to avoid unnecessary prefetching. It's the equivalent of a conditional 'throttleLatest'
            .conflate()
            .transform { isScrolling ->
                emit(isScrolling)
                if (isScrolling) delay(100.milliseconds)
            }

        val isCloseToStartOfLoadedTimelineFlow = combine(
            visibleItemsCountFlow,
            totalItemsCountFlow,
            firstVisibleItemIndexFlow,
        ) { visibleItemsCount, totalItemsCount, firstVisibleItemIndex ->
            firstVisibleItemIndex + visibleItemsCount >= totalItemsCount - 40
        }

        // If we have no timeline items, we need to back paginate to load some messages. This usually happens on all timelines except for live ones.
        // This automatic pagination was previously done by the SDK, and we received a `Reset` update, but now we need to do it ourselves.
        val isEmptyTimelineFlow = totalItemsCountFlow.map { it == 0 }

        combine(
            isCloseToStartOfLoadedTimelineFlow.distinctUntilChanged(),
            isScrollingFlow.distinctUntilChanged(),
            isEmptyTimelineFlow,
        ) { needsPrefetch, isScrolling, isEmptyAndNeedsBackPagination ->
            isEmptyAndNeedsBackPagination || needsPrefetch && isScrolling
        }
            .distinctUntilChanged()
            .collectLatest { needsPrefetch ->
                if (needsPrefetch) {
                    Timber.d("Prefetching pagination with ${lazyListState.layoutInfo.totalItemsCount} items")
                    latestPrefetch()
                }
            }
    }
}

@Composable
private fun BoxScope.TimelineScrollHelper(
    hasAnyEvent: Boolean,
    lazyListState: LazyListState,
    newEventState: NewEventState,
    isLive: Boolean,
    forceJumpToBottomVisibility: Boolean,
    forceJumpToReadMarkerVisibility: Boolean,
    focusRequestState: FocusRequestState,
    displayJumpToUnread: Boolean,
    jumpToUnread: JumpToUnreadState,
    areTimelineAnimationsEnabled: Boolean,
    onScrollFinishAt: (Int) -> Unit,
    onJumpToLive: () -> Unit,
    onFocusEventRender: () -> Unit,
    onMarkAllAsRead: () -> Unit,
    onFocusOnEvent: (EventId) -> Unit,
) {
    val coroutineScope = rememberCoroutineScope()
    val isScrollFinished by remember { computedStateOf { !lazyListState.isScrollInProgress } }
    val canAutoScroll by remember(isLive) {
        computedStateOf {
            lazyListState.firstVisibleItemIndex < 3 && isLive
        }
    }
    val isJumpToUnreadVisible by remember(jumpToUnread, forceJumpToReadMarkerVisibility) {
        computedStateOf {
            if (forceJumpToReadMarkerVisibility) return@computedStateOf true
            when (val jtu = jumpToUnread) {
                JumpToUnreadState.Hidden -> false
                // Marker is outside the loaded window — we have no on-screen anchor, so just show.
                is JumpToUnreadState.OutOfWindow -> true
                // Marker is in the loaded window — hide once it's scrolled into the visible range.
                is JumpToUnreadState.InWindow -> {
                    val lastVisibleIndex = lazyListState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: return@computedStateOf false
                    jtu.index > lastVisibleIndex
                }
            }
        }
    }
    val isJumpToBottomVisible = !canAutoScroll || forceJumpToBottomVisibility || !isLive
    var jumpToLiveHandled by remember { mutableStateOf(true) }

    val latestOnScrollFinishAt by rememberUpdatedState(onScrollFinishAt)
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    /**
     * Report the first visible item index to the presenter, which can send a read receipt.
     * The report is delayed until the screen is at least started, so that events received while the app is not
     * visible (for instance after a sync triggered by a push while the phone is locked) are not marked as read.
     */
    suspend fun reportScrollFinishedAt(firstVisibleIndex: Int) {
        lifecycle.withStarted {
            latestOnScrollFinishAt(firstVisibleIndex)
        }
    }

    /**
     * @param force If true, ensure we settle at the bottom even if the user is already seeing the most recent item.
     * This fixes the issue where the user is seeing typing notification and so the read receipt is not sent
     * when a new message comes in.
     *
     * When already at the bottom, the read receipts are still sent by invoking [reportScrollFinishedAt] directly.
     */
    fun scrollToBottom(force: Boolean) {
        coroutineScope.launch {
            val firstVisibleIndex = lazyListState.firstVisibleItemIndex
            val isAtBottom = firstVisibleIndex == 0 && lazyListState.firstVisibleItemScrollOffset == 0
            when {
                firstVisibleIndex > 10 -> {
                    lazyListState.scrollToItem(0)
                    // This scroll starts and ends in the same frame, so `isScrollInProgress` never changes for the composition: report it directly
                    reportScrollFinishedAt(0)
                }
                areTimelineAnimationsEnabled && !isAtBottom -> {
                    // The items may be animating, see [animateScrollToBottom]
                    lazyListState.animateScrollToBottom()
                    reportScrollFinishedAt(0)
                }
                firstVisibleIndex != 0 -> lazyListState.animateScrollToItem(0)
                force && !isAtBottom -> {
                    lazyListState.scrollToItem(0)
                    reportScrollFinishedAt(0)
                }
                force -> reportScrollFinishedAt(0)
            }
        }
    }

    fun jumpToBottom() {
        if (isLive) {
            scrollToBottom(force = false)
        } else {
            jumpToLiveHandled = false
            onJumpToLive()
        }
    }

    fun jumpToReadMarker() {
        when (val jtu = jumpToUnread) {
            JumpToUnreadState.Hidden -> Unit
            is JumpToUnreadState.InWindow -> coroutineScope.launch {
                lazyListState.animateScrollToItemCenter(jtu.index)
            }
            is JumpToUnreadState.OutOfWindow -> onFocusOnEvent(jtu.eventId)
        }
    }

    LaunchedEffect(jumpToLiveHandled, isLive) {
        if (!jumpToLiveHandled && isLive) {
            lazyListState.scrollToItem(0)
            jumpToLiveHandled = true
        }
    }

    val latestOnFocusEventRender by rememberUpdatedState(onFocusEventRender)
    LaunchedEffect(focusRequestState) {
        if (focusRequestState is FocusRequestState.Success && focusRequestState.isIndexed && !focusRequestState.rendered) {
            lazyListState.animateScrollToItemCenter(focusRequestState.index)
            latestOnFocusEventRender()
        }
    }

    LaunchedEffect(canAutoScroll, newEventState) {
        val shouldScrollToBottom = isScrollFinished && when (newEventState) {
            is NewEventState.FromOther -> canAutoScroll
            NewEventState.FromMe -> true
            NewEventState.None -> false
        }
        if (shouldScrollToBottom) {
            scrollToBottom(force = true)
        }
    }

    LaunchedEffect(isScrollFinished, hasAnyEvent) {
        if (isScrollFinished && hasAnyEvent) {
            // Notify the parent composable about the first visible item index when scrolling finishes
            reportScrollFinishedAt(lazyListState.firstVisibleItemIndex)
        }
    }

    Column(
        modifier = Modifier
            .align(Alignment.BottomEnd)
            .padding(end = 24.dp, bottom = 16.dp)
    ) {
        JumpToPositionButton(
            icon = CompoundIcons.ChevronUp(),
            contentDescription = stringResource(id = CommonStrings.a11y_jump_to_unread_messages),
            modifier = Modifier.padding(bottom = 12.dp),
            isVisible = isJumpToUnreadVisible,
            hasUnread = true,
            onClick = ::jumpToReadMarker,
            onMarkAsRead = onMarkAllAsRead,
            testTag = TestTags.jumpToUnreadButton,
        )
        // Reserves space for the jump to bottom button so the jump to unread button above
        // stays in the same position regardless of whether the jump to bottom button is visible.
        Box(modifier = Modifier.size(36.dp)) {
            JumpToPositionButton(
                icon = CompoundIcons.ChevronDown(),
                contentDescription = stringResource(id = CommonStrings.a11y_jump_to_bottom),
                isVisible = isJumpToBottomVisible,
                hasUnread = displayJumpToUnread && newEventState is NewEventState.FromOther,
                onClick = ::jumpToBottom,
                onMarkAsRead = onMarkAllAsRead,
                testTag = TestTags.jumpToBottomButton,
                dotAlignment = Alignment.BottomCenter,
            )
        }
    }
}

@Composable
private fun JumpToPositionButton(
    icon: ImageVector,
    contentDescription: String,
    isVisible: Boolean,
    hasUnread: Boolean,
    onClick: () -> Unit,
    onMarkAsRead: () -> Unit,
    testTag: TestTag,
    modifier: Modifier = Modifier,
    dotAlignment: Alignment = Alignment.TopCenter,
) {
    AnimatedVisibility(
        modifier = modifier,
        visible = isVisible,
        enter = scaleIn(animationSpec = tween(220), initialScale = 0.8f) + fadeIn(animationSpec = tween(220)),
        exit = scaleOut(animationSpec = tween(180), targetScale = 0.8f) + fadeOut(animationSpec = tween(180)),
    ) {
        var menuExpanded by remember { mutableStateOf(false) }
        Box {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .background(color = ElementTheme.colors.bgCanvasDefault, shape = CircleShape)
                    .clip(CircleShape)
                    .border(1.dp, ElementTheme.colors.borderDisabled, CircleShape)
                    .combinedClickable(
                        interactionSource = null,
                        indication = ripple(focusRingShape = CircleShape),
                        onClick = onClick,
                        onLongClick = { menuExpanded = true },
                        onLongClickLabel = stringResource(CommonStrings.action_open_context_menu),
                    )
                    .testTag(testTag),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    modifier = Modifier.size(24.dp),
                    imageVector = icon,
                    contentDescription = contentDescription,
                    tint = ElementTheme.colors.iconSecondary,
                )
                val menuTransitionState = remember { MutableTransitionState(false) }
                    .apply { targetState = menuExpanded }
                if (menuTransitionState.currentState || menuTransitionState.targetState) {
                    val gapPx = with(LocalDensity.current) { 8.dp.roundToPx() }
                    val positionProvider = remember(gapPx) { CenterStartOfAnchorPositionProvider(gapPx) }
                    Popup(
                        popupPositionProvider = positionProvider,
                        onDismissRequest = { menuExpanded = false },
                        properties = PopupProperties(focusable = true),
                    ) {
                        // Anchor the scale to the right-center edge so the menu visually grows
                        // outward from the FAB it's attached to.
                        val transformOrigin = TransformOrigin(pivotFractionX = 1f, pivotFractionY = 0.5f)
                        AnimatedVisibility(
                            visibleState = menuTransitionState,
                            enter = scaleIn(
                                animationSpec = tween(180),
                                initialScale = 0.9f,
                                transformOrigin = transformOrigin,
                            ) + fadeIn(animationSpec = tween(180)),
                            exit = scaleOut(
                                animationSpec = tween(140),
                                targetScale = 0.9f,
                                transformOrigin = transformOrigin,
                            ) + fadeOut(animationSpec = tween(140)),
                        ) {
                            // Hand-rolled instead of DropdownMenuItem: padding here is tighter
                            // than DropdownMenuItem's 12.dp default to match the Figma spec.
                            Row(
                                modifier = Modifier
                                    .shadow(elevation = 1.dp, shape = RoundedCornerShape(8.dp))
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(ElementTheme.colors.bgCanvasDefaultLevel1)
                                    .border(1.dp, ElementTheme.colors.borderDisabled, RoundedCornerShape(8.dp))
                                    .clickable(
                                        interactionSource = null,
                                        indication = ripple(focusRingShape = RoundedCornerShape(8.dp)),
                                    ) {
                                        menuExpanded = false
                                        onMarkAsRead()
                                    }
                                    .padding(horizontal = 12.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = CompoundIcons.MarkAsRead(),
                                    contentDescription = null,
                                    tint = ElementTheme.colors.iconTertiary,
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = stringResource(id = CommonStrings.action_mark_as_read),
                                    color = ElementTheme.colors.textPrimary,
                                    style = ElementTheme.typography.fontBodyLgRegular,
                                )
                            }
                        }
                    }
                }
            }
            val dotYOffset = if (dotAlignment == Alignment.BottomCenter) 4.dp else (-4).dp
            if (hasUnread) {
                UnreadIndicatorAtom(
                    modifier = Modifier
                        .align(dotAlignment)
                        .offset { IntOffset(x = 0, y = dotYOffset.roundToPx()) },
                    border = BorderStroke(2.dp, ElementTheme.colors.bgCanvasDefault),
                    count = 0,
                )
            }
        }
    }
}

@PreviewsDayNight
@Composable
internal fun TimelineViewPreview(
    @PreviewParameter(TimelineItemEventContentPreviewParam::class) content: TimelineItemEventContent
) = ElementPreview {
    val timelineItems = aTimelineItemList(content)
    val timelineEvents = timelineItems.filterIsInstance<TimelineItem.Event>()
    val lastEventIdFromMe = timelineEvents.firstOrNull { it.isMine }?.eventId
    val lastEventIdFromOther = timelineEvents.firstOrNull { !it.isMine }?.eventId
    CompositionLocalProvider(
        LocalTimelineItemPresenterFactories provides aFakeTimelineItemPresenterFactories(),
    ) {
        TimelineView(
            state = aTimelineState(
                timelineItems = timelineItems,
                timelineRoomInfo = aTimelineRoomInfo(
                    pinnedEventIds = listOfNotNull(lastEventIdFromMe, lastEventIdFromOther)
                ),
                focusedEventIndex = 0,
            ),
            timelineProtectionState = aTimelineProtectionState(),
            onUserDataClick = {},
            onLinkClick = {},
            onContentClick = {},
            onMessageLongClick = {},
            onSwipeToReply = {},
            onReactionClick = { _, _ -> },
            onReactionLongClick = { _, _ -> },
            onJoinCallClick = {},
            onMoreReactionsClick = {},
            onReadReceiptClick = {},
            onGalleryItemClick = { _, _ -> },
            forceJumpToBottomVisibility = true,
        )
    }
}

@PreviewsDayNight
@Composable
internal fun TimelineViewSelectionModePreview() = ElementPreview {
    val timelineItems = aTimelineItemList(aTimelineItemTextContent())
    val selectedEventId = checkNotNull(timelineItems.filterIsInstance<TimelineItem.Event>().first { SelectionAction.Forward.canApplyTo(it) }.eventId)
    CompositionLocalProvider(
        LocalTimelineItemPresenterFactories provides aFakeTimelineItemPresenterFactories(),
    ) {
        TimelineView(
            state = aTimelineState(
                timelineItems = timelineItems,
                selectionState = SelectionState.Active(SelectionAction.Forward, persistentSetOf(selectedEventId)),
            ),
            timelineProtectionState = aTimelineProtectionState(),
            onUserDataClick = {},
            onLinkClick = {},
            onContentClick = {},
            onMessageLongClick = {},
            onSwipeToReply = {},
            onReactionClick = { _, _ -> },
            onReactionLongClick = { _, _ -> },
            onJoinCallClick = {},
            onMoreReactionsClick = {},
            onReadReceiptClick = {},
            onGalleryItemClick = { _, _ -> },
            forceJumpToBottomVisibility = true,
        )
    }
}

// The jump-to-unread FAB's indicator is always rendered when the FAB is visible — in
// production the FAB only appears when unread content exists above. So `hasUnreadAbove`
// here only varies the scroll-target state, not the upper indicator's visibility.
@Composable
private fun TimelineViewWithReadMarker(
    hasUnreadAbove: Boolean,
    hasUnreadBelow: Boolean,
) {
    val timelineItems = persistentListOf<TimelineItem>(
        aTimelineItemEvent(isMine = false),
        aTimelineItemEvent(isMine = false),
        aTimelineItemEvent(isMine = true),
        aTimelineItemEvent(isMine = false),
        aTimelineItemEvent(isMine = false),
        aTimelineItemEvent(isMine = false),
    )
    CompositionLocalProvider(
        LocalTimelineItemPresenterFactories provides aFakeTimelineItemPresenterFactories(),
    ) {
        TimelineView(
            state = aTimelineState(
                timelineItems = timelineItems,
                displayJumpToUnread = true,
                // Index points past the loaded items, mirroring the real-world state the FAB
                // represents: the user has scrolled past the read marker, so it's no longer in
                // view. The actual scroll target doesn't matter for a static preview.
                jumpToUnread = if (hasUnreadAbove) JumpToUnreadState.InWindow(timelineItems.size) else JumpToUnreadState.Hidden,
                newEventState = if (hasUnreadBelow) NewEventState.FromOther else NewEventState.None,
            ),
            timelineProtectionState = aTimelineProtectionState(),
            onUserDataClick = {},
            onLinkClick = {},
            onContentClick = {},
            onGalleryItemClick = { _, _ -> },
            onMessageLongClick = {},
            onSwipeToReply = {},
            onReactionClick = { _, _ -> },
            onReactionLongClick = { _, _ -> },
            onMoreReactionsClick = {},
            onReadReceiptClick = {},
            forceJumpToBottomVisibility = true,
            forceJumpToReadMarkerVisibility = true,
            onJoinCallClick = { },
        )
    }
}

@PreviewsDayNight
@Composable
internal fun TimelineViewWithReadMarkerJumpToUnreadIndicatorOnlyPreview() = ElementPreview {
    TimelineViewWithReadMarker(hasUnreadAbove = false, hasUnreadBelow = false)
}

@PreviewsDayNight
@Composable
internal fun TimelineViewWithReadMarkerBothIndicatorsPreview() = ElementPreview {
    TimelineViewWithReadMarker(hasUnreadAbove = true, hasUnreadBelow = true)
}

/**
 * Anchors the popup so its right edge sits [gapPx] to the left of the anchor and its vertical
 * center matches the anchor's. Adapts to localized menu widths and FAB size; coerced to stay
 * on-screen.
 */
private class CenterStartOfAnchorPositionProvider(
    private val gapPx: Int,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val x = anchorBounds.left - popupContentSize.width - gapPx
        val y = anchorBounds.top + (anchorBounds.height - popupContentSize.height) / 2
        return IntOffset(
            x = x.coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0)),
            y = y.coerceIn(0, (windowSize.height - popupContentSize.height).coerceAtLeast(0)),
        )
    }
}
