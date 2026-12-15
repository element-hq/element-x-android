/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.home.impl.search

import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import dev.zacsweers.metro.Inject
import io.element.android.features.home.impl.search.history.SearchHistoryResult
import io.element.android.features.home.impl.search.history.SearchHistoryStore
import io.element.android.libraries.androidutils.filesize.FileSizeFormatter
import io.element.android.libraries.architecture.AsyncData
import io.element.android.libraries.architecture.Presenter
import io.element.android.libraries.core.coroutine.CoroutineDispatchers
import io.element.android.libraries.dateformatter.api.DateFormatter
import io.element.android.libraries.dateformatter.api.DateFormatterMode
import io.element.android.libraries.eventformatter.api.RoomLatestEventFormatter
import io.element.android.libraries.featureflag.api.FeatureFlagService
import io.element.android.libraries.featureflag.api.FeatureFlags
import io.element.android.libraries.matrix.api.MatrixClient
import io.element.android.libraries.matrix.api.permalink.PermalinkParser
import io.element.android.libraries.matrix.api.room.RoomInfo
import io.element.android.libraries.matrix.api.roomlist.LatestEventValue
import io.element.android.libraries.matrix.api.roomlist.RoomListFilter
import io.element.android.libraries.matrix.api.search.MessageSearch
import io.element.android.libraries.matrix.api.search.MessageSearchPaginationState
import io.element.android.libraries.matrix.api.search.MessageSearchResult
import io.element.android.libraries.matrix.api.search.MessageSearchService
import io.element.android.libraries.matrix.api.search.SearchBackfillStrategy
import io.element.android.libraries.matrix.api.timeline.item.event.AudioMessageType
import io.element.android.libraries.matrix.api.timeline.item.event.FileMessageType
import io.element.android.libraries.matrix.api.timeline.item.event.ImageMessageType
import io.element.android.libraries.matrix.api.timeline.item.event.MessageContent
import io.element.android.libraries.matrix.api.timeline.item.event.MessageTypeWithAttachment
import io.element.android.libraries.matrix.api.timeline.item.event.StickerMessageType
import io.element.android.libraries.matrix.api.timeline.item.event.VideoMessageType
import io.element.android.libraries.matrix.api.timeline.item.event.VoiceMessageType
import io.element.android.libraries.matrix.api.timeline.item.event.isMediaContent
import io.element.android.libraries.matrix.ui.components.AttachmentThumbnailType
import io.element.android.libraries.matrix.ui.messages.toPlainText
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import timber.log.Timber
import kotlin.time.Duration.Companion.milliseconds

@Inject
class GlobalSearchPresenter(
    private val roomListSearchDataSourceFactory: RoomListSearchDataSource.Factory,
    private val messageSearchService: MessageSearchService,
    private val featureFlagService: FeatureFlagService,
    private val latestEventFormatter: RoomLatestEventFormatter,
    private val dateFormatter: DateFormatter,
    private val fileSizeFormatter: FileSizeFormatter,
    private val permalinkParser: PermalinkParser,
    private val coroutineDispatchers: CoroutineDispatchers,
    private val matrixClient: MatrixClient,
    private val searchHistoryStore: SearchHistoryStore,
) : Presenter<GlobalSearchState> {
    @Composable
    override fun present(): GlobalSearchState {
        val coroutineScope = rememberCoroutineScope()
        val isEnabled by produceState(false) {
            featureFlagService.isFeatureEnabledFlow(FeatureFlags.MessageSearch).collectLatest { value = it }
        }

        val roomListSearchDataSource = remember { roomListSearchDataSourceFactory.create(coroutineScope = coroutineScope) }
        val queryState = rememberTextFieldState()
        var isSearchActive by remember { mutableStateOf(false) }
        var searchResults: AsyncData<GlobalSearchResults> by remember { mutableStateOf(AsyncData.Uninitialized) }
        var currentTarget: GlobalSearchTarget by remember { mutableStateOf(GlobalSearchTarget.ROOMS) }
        val currentMessageSearch: MessageSearch = remember { messageSearchService.createMessageSearch(scope = coroutineScope) }
        var showLearnMoreBottomSheet by rememberSaveable { mutableStateOf(false) }

        StartSearchBackfillWhenVisible(isEnabled = isEnabled, isSearchActive = isSearchActive)

        val searchHistory by produceState<AsyncData<ImmutableList<SearchHistoryListItem>>>(initialValue = AsyncData.Uninitialized) {
            searchHistoryStore.history.collectLatest { history ->
                val mappedHistoryItems = history.mapNotNull { result ->
                    when (result) {
                        is SearchHistoryResult.Query -> SearchHistoryListItem.Query(term = result.term)
                        is SearchHistoryResult.Room -> {
                            val roomInfo = matrixClient.getRoomInfo(result.roomId).getOrNull() ?: return@mapNotNull null
                            SearchHistoryListItem.Room(roomId = result.roomId, roomInfo = roomInfo)
                        }
                    }
                }
                value = AsyncData.Success(mappedHistoryItems.toImmutableList())
            }
        }

        LaunchedEffect(queryState.text) {
            // Add a delay to avoid performing too many searches in a short period of time, which can be expensive
            delay(200.milliseconds)

            searchResults = if (queryState.text.isNotEmpty()) {
                AsyncData.Loading(prevData = searchResults.dataOrNull())
            } else {
                AsyncData.Uninitialized
            }

            // Apply the query to the room list search, looking only for joined rooms matching the query
            launch {
                roomListSearchDataSource.setSearchQuery(
                    searchQuery = queryState.text.toString(),
                    additionalFilters = RoomListFilter.Joined,
                )
            }
            // Apply the query to the message search too
            launch {
                currentMessageSearch.setQuery(queryState.text.toString())
                    .onFailure { Timber.e(it, "Could not set query for message search") }
            }
        }

        LaunchedEffect(currentTarget) {
            if (queryState.text.isNotEmpty()) {
                searchResults = AsyncData.Loading()
            }

            when (currentTarget) {
                GlobalSearchTarget.ROOMS -> {
                    roomListSearchDataSource.roomSummaries.collectLatest { results ->
                        Timber.d("Room list search found ${results.size} items")
                        // The room list data source always returns some values, even if the query is empty,
                        // so we only want to update the search results if the query is not empty
                        searchResults = if (queryState.text.isNotEmpty()) {
                            AsyncData.Success(GlobalSearchResults.RoomListResults(results = results))
                        } else {
                            AsyncData.Uninitialized
                        }
                    }
                }
                GlobalSearchTarget.MESSAGES -> {
                    Timber.d("Message search found ${currentMessageSearch.results.value.size} items")
                    combine(
                        currentMessageSearch.results,
                        currentMessageSearch.paginationState,
                    ) { results, paginationState ->
                        Pair(results, paginationState)
                    }.collectLatest { (results, paginationState) ->
                        Timber.d("Message search found ${results.size} items, pagination state: $paginationState")

                        // This is an intermediate state, where we received a signal that the current search finished, but the results have not been
                        // received yet.
                        if (paginationState is MessageSearchPaginationState.Idle && !paginationState.endReached && results.isEmpty()) {
                            return@collectLatest
                        }

                        // Try processing the results in parallel to speed up the processing time, since we have to wait until we get the room info for each
                        // result, which can be slow if we have a lot of results. The original order is kept by using `awaitAll()`.
                        val mappedResults = results.map { result ->
                            async(coroutineDispatchers.computation) {
                                val roomInfo = matrixClient.getRoomInfo(result.roomId).getOrNull() ?: return@async null
                                val formattedTimestamp = dateFormatter.format(
                                    timestamp = result.timestamp,
                                    mode = DateFormatterMode.TimeOrDate,
                                    useRelative = true
                                )

                                if (!result.content.isMediaContent()) {
                                    mapMessageContent(result, roomInfo, formattedTimestamp)
                                } else {
                                    mapMediaContent(result, roomInfo, formattedTimestamp)
                                }
                            }
                        }
                            .awaitAll()
                            .mapNotNull { it }

                        searchResults = when {
                            queryState.text.isEmpty() -> AsyncData.Uninitialized
                            mappedResults.isNotEmpty() -> {
                                AsyncData.Success(GlobalSearchResults.MessageSearchResults(results = mappedResults.toImmutableList()))
                            }
                            paginationState is MessageSearchPaginationState.Idle && paginationState.endReached -> {
                                AsyncData.Success(GlobalSearchResults.MessageSearchResults(results = persistentListOf()))
                            }
                            paginationState is MessageSearchPaginationState.Loading -> {
                                AsyncData.Loading(prevData = searchResults.dataOrNull())
                            }
                            else -> {
                                AsyncData.Uninitialized
                            }
                        }
                    }
                }
            }
        }

        fun handleEvent(event: GlobalSearchEvent) {
            when (event) {
                GlobalSearchEvent.ClearQuery -> coroutineScope.launch {
                    searchResults = AsyncData.Uninitialized
                    queryState.clearText()
                }
                GlobalSearchEvent.ToggleSearchVisibility -> {
                    isSearchActive = !isSearchActive
                    queryState.clearText()
                }
                is GlobalSearchEvent.UpdateVisibleRange -> {
                    when (currentTarget) {
                        GlobalSearchTarget.ROOMS -> coroutineScope.launch {
                            // TODO Maybe this is not needed? We're not displaying the latest event or timestamp info so maybe we dont need to subscribe
                            //  to the room info for each room in the search results.
                            roomListSearchDataSource.updateVisibleRange(event.range)
                        }
                        GlobalSearchTarget.MESSAGES -> coroutineScope.launch {
                            val currentCount = (searchResults.dataOrNull() as? GlobalSearchResults.MessageSearchResults)?.results?.size ?: 0
                            val currentPaginationState = currentMessageSearch.paginationState.value
                            val canPaginate = currentPaginationState is MessageSearchPaginationState.Idle && !currentPaginationState.endReached
                            if (event.range.last >= currentCount - 10 && canPaginate) {
                                currentMessageSearch.paginate()
                            }
                        }
                    }
                }
                is GlobalSearchEvent.UpdateTarget -> currentTarget = event.target
                GlobalSearchEvent.SaveQueryToHistory -> {
                    val term = queryState.text.toString()
                    if (term.isNotBlank()) {
                        coroutineScope.launch {
                            searchHistoryStore.add(SearchHistoryResult.Query(term))
                        }
                    }
                }
                is GlobalSearchEvent.SaveRoomToHistory -> coroutineScope.launch {
                    searchHistoryStore.add(SearchHistoryResult.Room(event.roomId))
                }
                is GlobalSearchEvent.SearchHistoryResultSelected -> {
                    when (event.resultItem) {
                        is SearchHistoryListItem.Query -> coroutineScope.launch {
                            delay(300.milliseconds)
                            queryState.edit {
                                replace(0, length, event.resultItem.term)
                            }
                            searchResults = AsyncData.Loading()
                            currentTarget = GlobalSearchTarget.ROOMS
                        }
                        is SearchHistoryListItem.Room -> Unit
                    }
                }
                is GlobalSearchEvent.RemoveSearchHistoryResult -> coroutineScope.launch {
                    val currentHistory = searchHistoryStore.history.first()
                    val id = when (event.result) {
                        is SearchHistoryListItem.Query -> event.result.term
                        is SearchHistoryListItem.Room -> event.result.roomId.value
                    }
                    val result = currentHistory.find { it.id == id } ?: return@launch
                    searchHistoryStore.remove(result)
                }
                GlobalSearchEvent.ClearSearchHistory -> coroutineScope.launch {
                    searchHistoryStore.clear()
                }
                is GlobalSearchEvent.ToggleLearnMoreBottomSheet -> {
                    showLearnMoreBottomSheet = event.show
                }
            }
        }

        return GlobalSearchState(
            isEnabled = isEnabled,
            isSearchActive = isSearchActive,
            queryState = queryState,
            currentTarget = currentTarget,
            results = searchResults,
            history = searchHistory,
            showLearnMoreBottomSheet = showLearnMoreBottomSheet,
            eventSink = ::handleEvent,
        )
    }

    private fun mapMessageContent(
        result: MessageSearchResult,
        roomInfo: RoomInfo,
        formattedTimestamp: String,
    ): MessageSearchListItem.Message? {
        val body = latestEventFormatter.format(
            latestEvent = LatestEventValue.Remote(
                timestamp = result.timestamp,
                content = result.content,
                senderId = result.senderId,
                senderProfile = result.senderProfile,
                isOwn = matrixClient.isMe(result.senderId),
            ),
            isDmRoom = false,
        )
        return MessageSearchListItem.Message(
            messageSearchResult = result,
            body = body?.toString().orEmpty(),
            formattedTimestamp = formattedTimestamp,
            roomInfo = roomInfo,
        )
    }

    @Composable
    private fun StartSearchBackfillWhenVisible(
        isEnabled: Boolean,
        isSearchActive: Boolean,
    ) {
        val coroutineScope = rememberCoroutineScope()
        var hasBackfillRun by rememberSaveable { mutableStateOf(false) }
        if (isEnabled && isSearchActive && !hasBackfillRun) {
            DisposableEffect(Unit) {
                // When we open the message search, we want to backfill the search results so that we can show the user more results if they scroll down.
                val handle = matrixClient.searchBackfillService.startSearchBackfill(SearchBackfillStrategy.FOREGROUND).getOrNull()
                    ?: return@DisposableEffect onDispose {
                        Timber.w("Could not start search backfill, it may already be running.")
                    }

                val job = coroutineScope.launch(coroutineDispatchers.io) {
                    while (handle.isRunning()) {
                        delay(100.milliseconds)
                    }
                    hasBackfillRun = true
                }
                onDispose {
                    job.cancel()
                    handle.close()
                }
            }
        }
    }

    private fun mapMediaContent(
        result: MessageSearchResult,
        roomInfo: RoomInfo,
        formattedTimestamp: String,
    ): MessageSearchListItem.Media? {
        // The branch uses a guard, and only MessageContent with an attachment is relevant among the many EventContent subtypes
        @Suppress("ElseCaseInsteadOfExhaustiveWhen")
        val messageType = when (val content = result.content) {
            is MessageContent if content.type is MessageTypeWithAttachment -> content.type as MessageTypeWithAttachment
            else -> return null
        }

        val caption = messageType.toPlainText(permalinkParser, default = messageType.caption ?: messageType.filename)

        val thumbnailType = when (messageType) {
            is ImageMessageType -> AttachmentThumbnailType.Image
            is VideoMessageType -> AttachmentThumbnailType.Video
            is AudioMessageType -> AttachmentThumbnailType.Audio
            is VoiceMessageType -> AttachmentThumbnailType.Voice
            is FileMessageType -> AttachmentThumbnailType.File
            is StickerMessageType -> AttachmentThumbnailType.Image
        }
        val thumbnailSource = when (messageType) {
            is ImageMessageType -> messageType.info?.thumbnailSource ?: messageType.source
            is VideoMessageType -> messageType.info?.thumbnailSource
            is AudioMessageType -> null
            is VoiceMessageType -> null
            is FileMessageType -> null
            is StickerMessageType -> messageType.info?.thumbnailSource ?: messageType.source
        }
        val blurhash = when (messageType) {
            is ImageMessageType -> messageType.info?.blurhash
            is VideoMessageType -> messageType.info?.blurhash
            is AudioMessageType -> null
            is VoiceMessageType -> null
            is FileMessageType -> null
            is StickerMessageType -> messageType.info?.blurhash
        }

        val extension = messageType.filename.split(".").takeIf { it.size > 1 }?.lastOrNull()?.uppercase()
        val formattedSize = when (messageType) {
            is ImageMessageType -> messageType.info?.size
            is VideoMessageType -> messageType.info?.size
            is AudioMessageType -> messageType.info?.size
            is VoiceMessageType -> messageType.info?.size
            is FileMessageType -> messageType.info?.size
            is StickerMessageType -> messageType.info?.size
        }
            ?.let(fileSizeFormatter::format)

        val mediaContent = MediaSearchResultContent(
            filename = messageType.filename,
            extension = extension,
            caption = caption,
            formattedSize = formattedSize,
            thumbnailSource = thumbnailSource,
            thumbnailType = thumbnailType,
            blurhash = blurhash
        )

        return MessageSearchListItem.Media(
            messageSearchResult = result,
            mediaContent = mediaContent,
            formattedTimestamp = formattedTimestamp,
            roomInfo = roomInfo,
        )
    }
}
