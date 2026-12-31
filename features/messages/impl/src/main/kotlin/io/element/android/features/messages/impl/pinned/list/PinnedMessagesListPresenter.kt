/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2024, 2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.pinned.list

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import im.vector.app.features.analytics.plan.Interaction
import im.vector.app.features.analytics.plan.PinUnpinAction
import io.element.android.features.messages.api.timeline.HtmlConverterProvider
import io.element.android.features.messages.impl.UserEventPermissions
import io.element.android.features.messages.impl.actionlist.ActionListState
import io.element.android.features.messages.impl.actionlist.model.TimelineItemAction
import io.element.android.features.messages.impl.link.LinkState
import io.element.android.features.messages.impl.pinned.DefaultPinnedEventsTimelineProvider
import io.element.android.features.messages.impl.pinned.keepDisplayablePinnedEvents
import io.element.android.features.messages.impl.timeline.TimelineRoomInfo
import io.element.android.features.messages.impl.timeline.components.customreaction.CustomReactionState
import io.element.android.features.messages.impl.timeline.components.reactionsummary.ReactionSummaryState
import io.element.android.features.messages.impl.timeline.factories.TimelineItemsFactory
import io.element.android.features.messages.impl.timeline.factories.TimelineItemsFactoryConfig
import io.element.android.features.messages.impl.timeline.model.TimelineItem
import io.element.android.features.messages.impl.timeline.protection.TimelineProtectionState
import io.element.android.features.messages.impl.typing.TypingNotificationState
import io.element.android.features.messages.impl.userEventPermissionsAsState
import io.element.android.features.messages.impl.voicemessages.timeline.TimelineVoiceMessagePlaylist
import io.element.android.features.roomcall.api.aStandByCallState
import io.element.android.libraries.architecture.AsyncData
import io.element.android.libraries.architecture.Presenter
import io.element.android.libraries.designsystem.utils.snackbar.SnackbarDispatcher
import io.element.android.libraries.designsystem.utils.snackbar.SnackbarMessage
import io.element.android.libraries.di.annotations.SessionCoroutineScope
import io.element.android.libraries.featureflag.api.FeatureFlagService
import io.element.android.libraries.featureflag.api.FeatureFlags
import io.element.android.libraries.matrix.api.core.EventId
import io.element.android.libraries.matrix.api.room.JoinedRoom
import io.element.android.libraries.matrix.api.timeline.item.event.EventOrTransactionId
import io.element.android.libraries.preferences.api.store.AppPreferencesStore
import io.element.android.libraries.preferences.api.store.MessageTextSize
import io.element.android.libraries.ui.strings.CommonStrings
import io.element.android.libraries.voiceplayer.api.VoiceMessagePlaylistRegistry
import io.element.android.services.analytics.api.AnalyticsService
import io.element.android.services.analyticsproviders.api.trackers.captureInteraction
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import timber.log.Timber

@AssistedInject
class PinnedMessagesListPresenter(
    @Assisted private val navigator: PinnedMessagesListNavigator,
    private val room: JoinedRoom,
    timelineItemsFactoryCreator: TimelineItemsFactory.Creator,
    private val timelineProvider: DefaultPinnedEventsTimelineProvider,
    private val timelineProtectionPresenter: Presenter<TimelineProtectionState>,
    private val linkPresenter: Presenter<LinkState>,
    private val snackbarDispatcher: SnackbarDispatcher,
    @Assisted private val actionListPresenter: Presenter<ActionListState>,
    private val customReactionPresenter: Presenter<CustomReactionState>,
    private val reactionSummaryPresenter: Presenter<ReactionSummaryState>,
    @SessionCoroutineScope
    private val sessionCoroutineScope: CoroutineScope,
    private val analyticsService: AnalyticsService,
    private val featureFlagService: FeatureFlagService,
    private val appPreferencesStore: AppPreferencesStore,
    private val htmlConverterProvider: HtmlConverterProvider,
    private val voiceMessagePlaylistRegistry: VoiceMessagePlaylistRegistry,
    voiceMessagePlaylistFactory: TimelineVoiceMessagePlaylist.Factory,
) : Presenter<PinnedMessagesListState> {
    @AssistedFactory
    interface Factory {
        fun create(
            navigator: PinnedMessagesListNavigator,
            actionListPresenter: Presenter<ActionListState>,
        ): PinnedMessagesListPresenter
    }

    private val timelineItemsFactory: TimelineItemsFactory = timelineItemsFactoryCreator.create(
        config = TimelineItemsFactoryConfig(
            computeReadReceipts = false,
            computeReactions = true,
        )
    )

    private val autoPlayedEventId: MutableState<EventId?> = mutableStateOf(null)
    private val voiceMessagePlaylist = voiceMessagePlaylistFactory.create(
        onAutoPlayed = { autoPlayedEventId.value = it },
    )

    @Composable
    override fun present(): PinnedMessagesListState {
        htmlConverterProvider.Update()
        val roomInfo by room.roomInfoFlow.collectAsState()
        val userEventPermissions by room.userEventPermissionsAsState()
        val timelineRoomInfo by remember {
            derivedStateOf {
                TimelineRoomInfo(
                    currentUserId = room.sessionId,
                    isDm = roomInfo.isDm,
                    name = roomInfo.name,
                    // The pinned events timeline never shows read receipts.
                    renderReadReceipts = false,
                    // We don't need to compute those values
                    userHasPermissionToSendMessage = false,
                    userHasPermissionToSendReaction = userEventPermissions.canSendReaction,
                    // We do not care about the call state here.
                    roomCallState = aStandByCallState(),
                    // don't compute this value or the pin icon will be shown
                    pinnedEventIds = persistentListOf(),
                    typingNotificationState = TypingNotificationState(
                        renderTypingNotifications = false,
                        typingMembers = persistentListOf(),
                        reserveSpace = false,
                    ),
                    predecessorRoom = room.predecessorRoom(),
                )
            }
        }
        val timelineProtectionState = timelineProtectionPresenter.present()
        val linkState = linkPresenter.present()
        val customReactionState = customReactionPresenter.present()
        val reactionSummaryState = reactionSummaryPresenter.present()

        val displayThreadSummaries by featureFlagService.isFeatureEnabledFlow(FeatureFlags.Threads).collectAsState(false)
        val useNewTimelineEventRenderer by featureFlagService
            .isFeatureEnabledFlow(FeatureFlags.NewTimelineEventRenderer)
            .collectAsState(false)
        val timelineFontScale by remember {
            appPreferencesStore.getMessageTextSizeFlow().map { MessageTextSize.scaleOf(it) }
        }.collectAsState(initial = 1f)

        var pinnedMessageItems by remember {
            mutableStateOf<AsyncData<ImmutableList<TimelineItem>>>(AsyncData.Uninitialized)
        }
        PinnedMessagesListEffect(
            onItemsChange = { newItems ->
                pinnedMessageItems = newItems
                voiceMessagePlaylist.onTimelineItems(newItems.dataOrNull().orEmpty())
            }
        )
        DisposableEffect(Unit) {
            voiceMessagePlaylistRegistry.register(voiceMessagePlaylist)
            onDispose { voiceMessagePlaylistRegistry.unregister(voiceMessagePlaylist) }
        }

        fun handleEvent(event: PinnedMessagesListEvent) {
            when (event) {
                is PinnedMessagesListEvent.HandleAction -> sessionCoroutineScope.handleTimelineAction(event.action, event.event)
                is PinnedMessagesListEvent.OpenThread -> navigator.navigateToThread(event.threadRootId)
                is PinnedMessagesListEvent.ToggleReaction -> sessionCoroutineScope.toggleReaction(event.emoji, event.eventOrTransactionId)
                PinnedMessagesListEvent.OnAutoPlayedEventRender -> autoPlayedEventId.value = null
            }
        }

        return pinnedMessagesListState(
            timelineRoomInfo = timelineRoomInfo,
            timelineProtectionState = timelineProtectionState,
            linkState = linkState,
            displayThreadSummaries = displayThreadSummaries,
            timelineFontScale = timelineFontScale,
            useNewTimelineEventRenderer = useNewTimelineEventRenderer,
            userEventPermissions = userEventPermissions,
            timelineItems = pinnedMessageItems,
            customReactionState = customReactionState,
            reactionSummaryState = reactionSummaryState,
            eventSink = ::handleEvent,
        )
    }

    private fun CoroutineScope.toggleReaction(emoji: String, eventOrTransactionId: EventOrTransactionId) {
        launch {
            timelineProvider.invokeOnTimeline {
                toggleReaction(emoji, eventOrTransactionId)
            }
        }
    }

    // Only a few actions are available on pinned messages, listing all the other TimelineItemActions would not add value
    @Suppress("ElseCaseInsteadOfExhaustiveWhen")
    private fun CoroutineScope.handleTimelineAction(
        action: TimelineItemAction,
        targetEvent: TimelineItem.Event,
    ) = launch {
        when (action) {
            TimelineItemAction.ViewSource -> {
                navigator.navigateToEventDebugInfo(targetEvent.eventId, targetEvent.debugInfo)
            }
            TimelineItemAction.Forward -> {
                targetEvent.eventId?.let { eventId ->
                    navigator.forwardEvent(eventId)
                }
            }
            TimelineItemAction.Unpin -> handleUnpinAction(targetEvent)
            TimelineItemAction.ViewInTimeline -> {
                targetEvent.eventId?.let { eventId ->
                    analyticsService.captureInteraction(Interaction.Name.PinnedMessageListViewTimeline)
                    navigator.viewInTimeline(eventId)
                }
            }
            else -> Unit
        }
    }

    private suspend fun handleUnpinAction(targetEvent: TimelineItem.Event) {
        if (targetEvent.eventId == null) return
        analyticsService.capture(
            PinUnpinAction(
                from = PinUnpinAction.From.MessagePinningList,
                kind = PinUnpinAction.Kind.Unpin,
            )
        )
        timelineProvider.invokeOnTimeline {
            unpinEvent(targetEvent.eventId)
                .onFailure {
                    Timber.e(it, "Failed to unpin event ${targetEvent.eventId}")
                    snackbarDispatcher.post(SnackbarMessage(CommonStrings.common_error))
                }
        }
    }

    @Composable
    private fun PinnedMessagesListEffect(onItemsChange: (AsyncData<ImmutableList<TimelineItem>>) -> Unit) {
        val updatedOnItemsChange by rememberUpdatedState(onItemsChange)

        val timelineState by timelineProvider.timelineStateFlow.collectAsState()

        LaunchedEffect(timelineState) {
            when (val asyncTimeline = timelineState) {
                AsyncData.Uninitialized -> flowOf(AsyncData.Uninitialized)
                is AsyncData.Failure -> flowOf(AsyncData.Failure(asyncTimeline.error))
                is AsyncData.Loading -> flowOf(AsyncData.Loading())
                is AsyncData.Success -> {
                    val timelineItemsFlow = asyncTimeline.data.timelineItems
                    timelineItemsFlow
                        .onEach { items ->
                            timelineItemsFactory.replaceWith(
                                timelineItems = items.keepDisplayablePinnedEvents(),
                            )
                        }
                        .launchIn(this)

                    timelineItemsFactory.timelineItems.map { timelineItems ->
                        AsyncData.Success(timelineItems)
                    }
                }
            }
                .onEach { items ->
                    updatedOnItemsChange(items)
                }
                .launchIn(this)
        }
    }

    @Composable
    private fun pinnedMessagesListState(
        timelineRoomInfo: TimelineRoomInfo,
        timelineProtectionState: TimelineProtectionState,
        displayThreadSummaries: Boolean,
        timelineFontScale: Float,
        useNewTimelineEventRenderer: Boolean,
        linkState: LinkState,
        userEventPermissions: UserEventPermissions,
        timelineItems: AsyncData<ImmutableList<TimelineItem>>,
        customReactionState: CustomReactionState,
        reactionSummaryState: ReactionSummaryState,
        eventSink: (PinnedMessagesListEvent) -> Unit
    ): PinnedMessagesListState {
        return when (timelineItems) {
            AsyncData.Uninitialized, is AsyncData.Loading -> PinnedMessagesListState.Loading
            is AsyncData.Failure -> PinnedMessagesListState.Failed
            is AsyncData.Success -> {
                if (timelineItems.data.all { it is TimelineItem.Virtual }) {
                    PinnedMessagesListState.Empty
                } else {
                    val actionListState = actionListPresenter.present()
                    PinnedMessagesListState.Filled(
                        timelineRoomInfo = timelineRoomInfo,
                        timelineProtectionState = timelineProtectionState,
                        displayThreadSummaries = displayThreadSummaries,
                        timelineFontScale = timelineFontScale,
                        useNewTimelineEventRenderer = useNewTimelineEventRenderer,
                        linkState = linkState,
                        userEventPermissions = userEventPermissions,
                        timelineItems = timelineItems.data,
                        autoPlayedEventId = autoPlayedEventId.value,
                        actionListState = actionListState,
                        customReactionState = customReactionState,
                        reactionSummaryState = reactionSummaryState,
                        eventSink = eventSink
                    )
                }
            }
        }
    }
}
