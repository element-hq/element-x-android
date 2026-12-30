/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.voicemessages.timeline

import dev.zacsweers.metro.Inject
import io.element.android.features.contentscanner.api.ContentScannerService
import io.element.android.features.messages.impl.timeline.model.TimelineItem
import io.element.android.libraries.matrix.api.core.EventId
import io.element.android.libraries.matrix.ui.media.contentvalidation.EventContentValidationCache
import io.element.android.libraries.voiceplayer.api.VoiceMessage
import io.element.android.libraries.voiceplayer.api.VoiceMessagePlaylist
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.seconds

/**
 * The voice messages of a displayed timeline: a room, a thread or the pinned messages.
 */
class TimelineVoiceMessagePlaylist(
    private val contentScannerService: ContentScannerService,
    private val contentValidationCache: EventContentValidationCache,
    private val loadMore: suspend () -> Boolean,
    private val onAutoPlayed: (EventId) -> Unit,
) : VoiceMessagePlaylist {
    @Inject
    class Factory(
        private val contentScannerService: ContentScannerService,
        private val contentValidationCache: EventContentValidationCache,
    ) {
        /**
         * @param loadMore loads more recent items, and returns `false` if this is not possible.
         * @param onAutoPlayed called when a voice message starts without any action from the user.
         */
        fun create(
            loadMore: suspend () -> Boolean = { false },
            onAutoPlayed: (EventId) -> Unit,
        ) = TimelineVoiceMessagePlaylist(contentScannerService, contentValidationCache, loadMore, onAutoPlayed)
    }

    private val timelineItems = MutableStateFlow<List<TimelineItem>>(emptyList())

    fun onTimelineItems(items: List<TimelineItem>) {
        timelineItems.value = items
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun nextFlow(eventId: EventId): Flow<VoiceMessage?> {
        return timelineItems
            .map { it.findNextVoiceMessage(eventId) }
            .distinctUntilChanged()
            .mapLatest { next ->
                when (next) {
                    is NextVoiceMessage.Found -> next.voiceMessage.takeIf { it.isValid() }
                    NextVoiceMessage.NotLoaded -> {
                        // The result is not needed: a new value is emitted when the items are received.
                        @Suppress("RETURN_VALUE_NOT_USED")
                        loadMore()
                        null
                    }
                    NextVoiceMessage.None -> null
                }
            }
    }

    override suspend fun findNext(eventId: EventId): VoiceMessage? {
        repeat(MAX_LOAD_MORE) {
            val items = timelineItems.value
            when (val next = items.findNextVoiceMessage(eventId)) {
                is NextVoiceMessage.Found -> return next.voiceMessage.takeIf { it.isValid() }
                NextVoiceMessage.None -> return null
                NextVoiceMessage.NotLoaded -> {
                    if (!loadMore()) return null
                    // The items are received after the end of the pagination
                    withTimeoutOrNull(5.seconds) { timelineItems.first { it !== items } } ?: return null
                }
            }
        }
        return null
    }

    override fun onAutoPlay(eventId: EventId) = onAutoPlayed(eventId)

    /**
     * The content is usually scanned when it is displayed, but the next voice message may not be on screen.
     */
    private suspend fun VoiceMessage.isValid(): Boolean {
        val validationState = contentValidationCache[eventId]
        contentScannerService.scan(listOf(mediaSource), validationState)
        return validationState.getMediaStateFlow(mediaSource.safeUrl).first { !it.isLoading() }.isValid()
    }
}

/** Do not load the whole room if there are only state events after the voice message. */
private const val MAX_LOAD_MORE = 10
