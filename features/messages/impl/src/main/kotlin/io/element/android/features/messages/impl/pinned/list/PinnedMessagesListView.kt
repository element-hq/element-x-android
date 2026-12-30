/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2024, 2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.pinned.list

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.plus
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.unit.dp
import im.vector.app.features.analytics.plan.Interaction
import io.element.android.compound.tokens.generated.CompoundIcons
import io.element.android.features.messages.impl.R
import io.element.android.features.messages.impl.actionlist.ActionListEvent
import io.element.android.features.messages.impl.actionlist.ActionListView
import io.element.android.features.messages.impl.actionlist.model.TimelineItemAction
import io.element.android.features.messages.impl.link.LinkEvent
import io.element.android.features.messages.impl.link.LinkView
import io.element.android.features.messages.impl.timeline.ComposeLocalTimelineEventRendererConfig
import io.element.android.features.messages.impl.timeline.ProvideTimelineEventRendererConfig
import io.element.android.features.messages.impl.timeline.ScrollToAutoPlayedEventEffect
import io.element.android.features.messages.impl.timeline.TimelineEvent
import io.element.android.features.messages.impl.timeline.components.TimelineItemRow
import io.element.android.features.messages.impl.timeline.components.customreaction.CustomReactionBottomSheet
import io.element.android.features.messages.impl.timeline.components.customreaction.CustomReactionEvent
import io.element.android.features.messages.impl.timeline.components.event.TimelineItemEventContentView
import io.element.android.features.messages.impl.timeline.components.reactionsummary.ReactionSummaryEvent
import io.element.android.features.messages.impl.timeline.components.reactionsummary.ReactionSummaryView
import io.element.android.features.messages.impl.timeline.model.TimelineItem
import io.element.android.features.messages.impl.timeline.model.TimelineItemSelectionData
import io.element.android.features.messages.impl.timeline.model.event.TimelineItemPollContent
import io.element.android.features.messages.impl.timeline.protection.TimelineProtectionState
import io.element.android.features.poll.api.pollcontent.PollTitleView
import io.element.android.libraries.designsystem.atomic.molecules.IconTitleSubtitleMolecule
import io.element.android.libraries.designsystem.components.BigIcon
import io.element.android.libraries.designsystem.components.button.BackButton
import io.element.android.libraries.designsystem.components.dialogs.ErrorDialog
import io.element.android.libraries.designsystem.preview.ElementPreview
import io.element.android.libraries.designsystem.preview.PreviewsDayNight
import io.element.android.libraries.designsystem.theme.components.CircularProgressIndicator
import io.element.android.libraries.designsystem.theme.components.Scaffold
import io.element.android.libraries.designsystem.theme.components.TopAppBar
import io.element.android.libraries.designsystem.utils.lazyColumnContentPadding
import io.element.android.libraries.designsystem.utils.scaffoldScrollableContentInsets
import io.element.android.libraries.emoji.api.picker.EmojiPickerRenderer
import io.element.android.libraries.emoji.api.picker.NoOpEmojiPickerRenderer
import io.element.android.libraries.matrix.api.timeline.Timeline
import io.element.android.libraries.matrix.api.user.MatrixUser
import io.element.android.libraries.ui.common.layout.ContentAvoidingLayoutData
import io.element.android.libraries.ui.strings.CommonStrings
import io.element.android.services.analytics.compose.LocalAnalyticsService
import io.element.android.services.analyticsproviders.api.trackers.captureInteraction
import io.element.android.wysiwyg.link.Link

@Composable
fun PinnedMessagesListView(
    state: PinnedMessagesListState,
    onBackClick: () -> Unit,
    onEventClick: (event: TimelineItem.Event) -> Unit,
    onGalleryItemClick: (event: TimelineItem.Event, index: Int) -> Unit,
    onUserDataClick: (MatrixUser) -> Unit,
    onLinkClick: (Link) -> Unit,
    onLinkLongClick: (Link) -> Unit,
    emojiPickerRenderer: EmojiPickerRenderer,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier,
        topBar = {
            val analyticsService = LocalAnalyticsService.current
            PinnedMessagesListTopBar(
                state = state,
                onBackClick = {
                    analyticsService.captureInteraction(Interaction.Name.PinnedMessageBannerCloseListButton)
                    onBackClick()
                }
            )
        },
        content = { padding ->
            PinnedMessagesListContent(
                state = state,
                onEventClick = onEventClick,
                onGalleryItemClick = onGalleryItemClick,
                onUserDataClick = onUserDataClick,
                onLinkClick = onLinkClick,
                onLinkLongClick = onLinkLongClick,
                onErrorDismiss = onBackClick,
                emojiPickerRenderer = emojiPickerRenderer,
                modifier = Modifier
                    .padding(padding)
                    .consumeWindowInsets(padding),
            )
        },
        contentWindowInsets = scaffoldScrollableContentInsets,
    )
}

@Composable
private fun PinnedMessagesListTopBar(
    state: PinnedMessagesListState,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    TopAppBar(
        titleStr = state.title(),
        navigationIcon = { BackButton(onClick = onBackClick) },
        modifier = modifier,
    )
}

@Composable
private fun PinnedMessagesListContent(
    state: PinnedMessagesListState,
    onEventClick: (event: TimelineItem.Event) -> Unit,
    onGalleryItemClick: (event: TimelineItem.Event, index: Int) -> Unit,
    onUserDataClick: (MatrixUser) -> Unit,
    onLinkClick: (Link) -> Unit,
    onLinkLongClick: (Link) -> Unit,
    onErrorDismiss: () -> Unit,
    emojiPickerRenderer: EmojiPickerRenderer,
    modifier: Modifier = Modifier,
) {
    Box(modifier.fillMaxSize()) {
        when (state) {
            PinnedMessagesListState.Failed -> {
                ErrorDialog(
                    title = stringResource(id = CommonStrings.error_unknown),
                    content = stringResource(id = R.string.error_failed_loading_messages),
                    onSubmit = onErrorDismiss
                )
            }
            PinnedMessagesListState.Empty -> PinnedMessagesListEmpty()
            is PinnedMessagesListState.Filled -> PinnedMessagesListLoaded(
                state = state,
                displayThreadSummaries = state.displayThreadSummaries,
                onEventClick = onEventClick,
                onGalleryItemClick = onGalleryItemClick,
                onUserDataClick = onUserDataClick,
                onLinkClick = onLinkClick,
                onLinkLongClick = onLinkLongClick,
                emojiPickerRenderer = emojiPickerRenderer,
            )
            PinnedMessagesListState.Loading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
        }
    }
}

@Composable
private fun PinnedMessagesListEmpty(
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.padding(
            horizontal = 32.dp,
            vertical = 48.dp,
        ),
        contentAlignment = Alignment.Center,
    ) {
        val pinActionText = stringResource(id = CommonStrings.action_pin)
        IconTitleSubtitleMolecule(
            title = stringResource(id = R.string.screen_pinned_timeline_empty_state_headline),
            subTitle = stringResource(id = R.string.screen_pinned_timeline_empty_state_description, pinActionText),
            iconStyle = BigIcon.Style.Default(CompoundIcons.Pin()),
        )
    }
}

@Composable
private fun PinnedMessagesListLoaded(
    state: PinnedMessagesListState.Filled,
    displayThreadSummaries: Boolean,
    onEventClick: (event: TimelineItem.Event) -> Unit,
    onGalleryItemClick: (event: TimelineItem.Event, index: Int) -> Unit,
    onUserDataClick: (MatrixUser) -> Unit,
    onLinkClick: (Link) -> Unit,
    onLinkLongClick: (Link) -> Unit,
    emojiPickerRenderer: EmojiPickerRenderer,
    modifier: Modifier = Modifier,
) {
    fun onActionSelected(timelineItemAction: TimelineItemAction, event: TimelineItem.Event) {
        state.actionListState.eventSink(
            ActionListEvent.Clear
        )
        state.eventSink(
            PinnedMessagesListEvent.HandleAction(
                action = timelineItemAction,
                event = event,
            )
        )
    }

    fun onMessageLongClick(event: TimelineItem.Event) {
        state.actionListState.eventSink(
            ActionListEvent.ComputeForMessage(
                event = event,
                userEventPermissions = state.userEventPermissions,
            )
        )
    }

    fun onReactionClick(emoji: String, event: TimelineItem.Event) {
        state.eventSink(PinnedMessagesListEvent.ToggleReaction(emoji, event.eventOrTransactionId))
    }

    fun onReactionLongClick(emoji: String, event: TimelineItem.Event) {
        event.eventId?.let { eventId ->
            state.reactionSummaryState.eventSink(ReactionSummaryEvent.ShowReactionSummary(eventId, event.reactionsState.reactions, emoji))
        }
    }

    fun onMoreReactionsClick(event: TimelineItem.Event) {
        state.customReactionState.eventSink(CustomReactionEvent.ShowCustomReactionSheet(event))
    }

    ActionListView(
        state = state.actionListState,
        onSelectAction = ::onActionSelected,
        onCustomReactionClick = ::onMoreReactionsClick,
        onEmojiReactionClick = ::onReactionClick,
        onVerifiedUserSendFailureClick = {}
    )

    val rendererConfig = remember(
        state.timelineRoomInfo.currentUserId,
        state.timelineFontScale,
        state.useNewTimelineEventRenderer,
    ) {
        ComposeLocalTimelineEventRendererConfig(
            isComposeRendererEnabled = state.useNewTimelineEventRenderer,
            currentUserId = state.timelineRoomInfo.currentUserId,
            fontScale = state.timelineFontScale,
        )
    }
    val lazyListState = rememberLazyListState()
    ScrollToAutoPlayedEventEffect(
        eventId = state.autoPlayedEventId,
        timelineItems = state.timelineItems,
        lazyListState = lazyListState,
        onEventRender = { state.eventSink(PinnedMessagesListEvent.OnAutoPlayedEventRender) },
    )
    ProvideTimelineEventRendererConfig(rendererConfig) {
        LazyColumn(
            modifier = modifier.fillMaxSize(),
            state = lazyListState,
            reverseLayout = true,
            contentPadding = lazyColumnContentPadding + PaddingValues(vertical = 8.dp),
        ) {
            items(
                items = state.timelineItems,
                contentType = { timelineItem -> timelineItem.contentType() },
                key = { timelineItem -> timelineItem.identifier() },
            ) { timelineItem ->
                TimelineItemRow(
                    timelineItem = timelineItem,
                    timelineMode = Timeline.Mode.PinnedEvents,
                    timelineRoomInfo = state.timelineRoomInfo,
                    timelineProtectionState = state.timelineProtectionState,
                    isLastOutgoingMessage = false,
                    focusedEventId = null,
                    onUserDataClick = onUserDataClick,
                    onLinkClick = { link ->
                        state.linkState.eventSink(LinkEvent.OnLinkClick(link))
                    },
                    onLinkLongClick = onLinkLongClick,
                    onContentClick = onEventClick,
                    onGalleryItemClick = onGalleryItemClick,
                    onLongClick = ::onMessageLongClick,
                    displayThreadSummaries = displayThreadSummaries,
                    inReplyToClick = {},
                    onReactionClick = ::onReactionClick,
                    onReactionLongClick = ::onReactionLongClick,
                    onMoreReactionsClick = ::onMoreReactionsClick,
                    onReadReceiptClick = {},
                    onSwipeToReply = {},
                    onJoinCallClick = {},
                    eventSink = { timelineItemEvent ->
                        when (timelineItemEvent) {
                            is TimelineEvent.OpenThread -> state.eventSink(PinnedMessagesListEvent.OpenThread(timelineItemEvent.threadRootEventId))
                            is TimelineEvent.ShowSendFailureDialog,
                            is TimelineEvent.ComputeVerifiedUserSendFailure,
                            is TimelineEvent.ShowShieldDialog,
                            is TimelineEvent.LoadMore,
                            is TimelineEvent.NavigateToPredecessorOrSuccessorRoom,
                            is TimelineEvent.TimelineItemPollEvent,
                            TimelineEvent.StopLiveLocationShare,
                            is TimelineEvent.ValidateMedia -> Unit
                        }
                    },
                    eventContentView = { event, contentModifier, onContentLayoutChange ->
                        TimelineItemEventContentViewWrapper(
                            event = event,
                            timelineProtectionState = state.timelineProtectionState,
                            onContentClick = { onEventClick(event) },
                            onGalleryItemClick = { index -> onGalleryItemClick(event, index) },
                            onLongClick = { onMessageLongClick(event) },
                            onLinkClick = { link ->
                                state.linkState.eventSink(LinkEvent.OnLinkClick(link))
                            },
                            onLinkLongClick = onLinkLongClick,
                            modifier = contentModifier,
                            onContentLayoutChange = onContentLayoutChange
                        )
                    },
                    selectionData = TimelineItemSelectionData(),
                )
            }
        }
    }
    LinkView(
        state.linkState,
        onLinkValid = onLinkClick,
    )
    CustomReactionBottomSheet(
        state = state.customReactionState,
        onSelectEmoji = { eventOrTransactionId, emoji ->
            state.eventSink(PinnedMessagesListEvent.ToggleReaction(emoji.unicode, eventOrTransactionId))
        },
        emojiPickerRenderer = emojiPickerRenderer,
    )
    ReactionSummaryView(state = state.reactionSummaryState)
}

@Composable
private fun TimelineItemEventContentViewWrapper(
    event: TimelineItem.Event,
    timelineProtectionState: TimelineProtectionState,
    onContentClick: () -> Unit,
    onGalleryItemClick: (index: Int) -> Unit,
    onLinkClick: (Link) -> Unit,
    onLinkLongClick: (Link) -> Unit,
    onLongClick: (() -> Unit)?,
    onContentLayoutChange: (ContentAvoidingLayoutData) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (event.content is TimelineItemPollContent) {
        PollTitleView(
            title = event.content.question,
            isPollEnded = event.content.isEnded,
            modifier = modifier
        )
    } else {
        TimelineItemEventContentView(
            eventId = event.eventId,
            content = event.content,
            timelineProtectionState = timelineProtectionState,
            onGalleryItemClick = onGalleryItemClick,
            onLinkClick = onLinkClick,
            onLinkLongClick = onLinkLongClick,
            eventSink = { },
            modifier = modifier,
            onContentClick = onContentClick,
            onLongClick = onLongClick,
            onContentLayoutChange = onContentLayoutChange
        )
    }
}

@PreviewsDayNight
@Composable
internal fun PinnedMessagesListViewPreview(@PreviewParameter(PinnedMessagesListStatePreviewParam::class) state: PinnedMessagesListState) =
    ElementPreview {
        PinnedMessagesListView(
            state = state,
            onBackClick = {},
            onEventClick = { },
            onGalleryItemClick = { _, _ -> },
            onUserDataClick = {},
            onLinkClick = {},
            onLinkLongClick = {},
            emojiPickerRenderer = NoOpEmojiPickerRenderer,
        )
    }
