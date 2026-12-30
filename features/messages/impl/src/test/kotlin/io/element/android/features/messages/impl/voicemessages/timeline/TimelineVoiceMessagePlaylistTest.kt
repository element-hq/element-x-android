/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.voicemessages.timeline

import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import io.element.android.features.contentscanner.api.ContentScannerService
import io.element.android.features.messages.impl.timeline.aGroupedEvents
import io.element.android.features.messages.impl.timeline.aTimelineItemDaySeparator
import io.element.android.features.messages.impl.timeline.aTimelineItemEvent
import io.element.android.features.messages.impl.timeline.model.TimelineItem
import io.element.android.features.messages.impl.timeline.model.event.TimelineItemEventContent
import io.element.android.features.messages.impl.timeline.model.event.TimelineItemRedactedContent
import io.element.android.features.messages.impl.timeline.model.event.aTimelineItemEncryptedContent
import io.element.android.features.messages.impl.timeline.model.event.aTimelineItemImageContent
import io.element.android.features.messages.impl.timeline.model.event.aTimelineItemStateEventContent
import io.element.android.features.messages.impl.timeline.model.event.aTimelineItemTextContent
import io.element.android.features.messages.impl.timeline.model.event.aTimelineItemUnknownContent
import io.element.android.features.messages.impl.timeline.model.event.aTimelineItemVoiceContent
import io.element.android.features.messages.impl.timeline.model.virtual.TimelineItemLastForwardIndicatorModel
import io.element.android.features.messages.impl.timeline.model.virtual.TimelineItemLoadingIndicatorModel
import io.element.android.features.messages.impl.timeline.model.virtual.TimelineItemReadMarkerModel
import io.element.android.features.messages.impl.timeline.model.virtual.TimelineItemTypingNotificationModel
import io.element.android.features.messages.impl.timeline.model.virtual.TimelineItemVirtualModel
import io.element.android.libraries.matrix.api.core.UniqueId
import io.element.android.libraries.matrix.api.timeline.Timeline
import io.element.android.libraries.matrix.test.AN_EVENT_ID
import io.element.android.libraries.matrix.test.AN_EVENT_ID_2
import io.element.android.libraries.matrix.ui.media.contentvalidation.ContentValidationValue
import io.element.android.libraries.matrix.ui.media.contentvalidation.InMemoryEventContentValidationCache
import kotlinx.coroutines.test.runTest
import org.junit.Test

class TimelineVoiceMessagePlaylistTest {
    private val current = aTimelineItemEvent(eventId = AN_EVENT_ID, content = aTimelineItemVoiceContent(eventId = AN_EVENT_ID))
    private val next = aTimelineItemEvent(eventId = AN_EVENT_ID_2, content = aTimelineItemVoiceContent(eventId = AN_EVENT_ID_2))
    private val forwardLoader = aVirtual(TimelineItemLoadingIndicatorModel(Timeline.PaginationDirection.FORWARDS, 0))

    @Test
    fun `the next voice message is the first newer one`() {
        val newest = aTimelineItemEvent(content = aTimelineItemVoiceContent())
        assertThat(listOf(newest, next, current).nextId()).isEqualTo(AN_EVENT_ID_2)
        // Older voice messages are ignored
        assertThat(listOf(current, next).findNextVoiceMessage(AN_EVENT_ID)).isEqualTo(NextVoiceMessage.None)
        assertThat(listOf(next).findNextVoiceMessage(AN_EVENT_ID)).isEqualTo(NextVoiceMessage.None)
    }

    @Test
    fun `items which are not messages are skipped`() {
        val skipped = listOf(
            aTimelineItemDaySeparator(),
            aVirtual(TimelineItemReadMarkerModel),
            aVirtual(TimelineItemTypingNotificationModel),
            aVirtual(TimelineItemLastForwardIndicatorModel),
            aGroupedEvents(),
            anEvent(aTimelineItemStateEventContent()),
            anEvent(TimelineItemRedactedContent),
            anEvent(aTimelineItemEncryptedContent()),
        )
        for (item in skipped) {
            assertThat(listOf(next, item, current).nextId()).isEqualTo(AN_EVENT_ID_2)
        }
        assertThat((listOf(next) + skipped + current).nextId()).isEqualTo(AN_EVENT_ID_2)
    }

    @Test
    fun `other messages stop the search`() {
        for (content in listOf(aTimelineItemTextContent(), aTimelineItemImageContent(), aTimelineItemUnknownContent())) {
            assertThat(listOf(next, anEvent(content), current).findNextVoiceMessage(AN_EVENT_ID)).isEqualTo(NextVoiceMessage.None)
        }
        // A voice message being sent
        val localEcho = next.copy(eventId = null)
        assertThat(listOf(localEcho, current).findNextVoiceMessage(AN_EVENT_ID)).isEqualTo(NextVoiceMessage.None)
    }

    @Test
    fun `findNext loads more items until the next voice message is found`() = runTest {
        var loadCount = 0
        lateinit var playlist: TimelineVoiceMessagePlaylist
        playlist = createPlaylist(
            loadMore = {
                loadCount++
                val stateEvent = anEvent(aTimelineItemStateEventContent())
                playlist.onTimelineItems(if (loadCount == 1) listOf(forwardLoader, stateEvent, current) else listOf(next, stateEvent, current))
                true
            }
        )
        playlist.onTimelineItems(listOf(forwardLoader, current))
        assertThat(playlist.findNext(AN_EVENT_ID)?.eventId).isEqualTo(AN_EVENT_ID_2)
        assertThat(loadCount).isEqualTo(2)
    }

    @Test
    fun `findNext returns null if more items cannot be loaded or received`() = runTest {
        for (canLoadMore in listOf(true, false)) {
            val playlist = createPlaylist(loadMore = { canLoadMore })
            playlist.onTimelineItems(listOf(forwardLoader, current))
            assertThat(playlist.findNext(AN_EVENT_ID)).isNull()
        }
    }

    @Test
    fun `only a voice message with a valid content is returned`() = runTest {
        for (value in listOf(ContentValidationValue.Valid, ContentValidationValue.Invalid, ContentValidationValue.Unknown)) {
            val playlist = createPlaylist(scanResult = value)
            playlist.onTimelineItems(listOf(next, current))
            val expected = AN_EVENT_ID_2.takeIf { value.isValid() }
            assertThat(playlist.findNext(AN_EVENT_ID)?.eventId).isEqualTo(expected)
            playlist.nextFlow(AN_EVENT_ID).test {
                assertThat(awaitItem()?.eventId).isEqualTo(expected)
            }
        }
    }

    @Test
    fun `nextFlow is updated when a voice message is received`() = runTest {
        val playlist = createPlaylist()
        playlist.onTimelineItems(listOf(current))
        playlist.nextFlow(AN_EVENT_ID).test {
            assertThat(awaitItem()).isNull()
            playlist.onTimelineItems(listOf(next, current))
            assertThat(awaitItem()?.eventId).isEqualTo(AN_EVENT_ID_2)
        }
    }

    private fun List<TimelineItem>.nextId() = (findNextVoiceMessage(AN_EVENT_ID) as? NextVoiceMessage.Found)?.voiceMessage?.eventId

    private fun anEvent(content: TimelineItemEventContent) = aTimelineItemEvent(content = content)

    private fun aVirtual(model: TimelineItemVirtualModel) = TimelineItem.Virtual(UniqueId("virtual"), model)

    private fun createPlaylist(
        scanResult: ContentValidationValue = ContentValidationValue.Valid,
        loadMore: suspend () -> Boolean = { false },
    ) = aTimelineVoiceMessagePlaylistFactory(scanResult).create(loadMore = loadMore, onAutoPlayed = {})
}

internal fun aTimelineVoiceMessagePlaylistFactory(
    scanResult: ContentValidationValue = ContentValidationValue.Valid,
) = TimelineVoiceMessagePlaylist.Factory(
    contentScannerService = ContentScannerService { mediaSources, state ->
        mediaSources.forEach { state.update(it.safeUrl, scanResult) }
    },
    contentValidationCache = InMemoryEventContentValidationCache(),
)
