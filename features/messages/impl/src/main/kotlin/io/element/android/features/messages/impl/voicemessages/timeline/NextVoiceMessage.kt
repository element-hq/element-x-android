/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.voicemessages.timeline

import io.element.android.features.messages.impl.timeline.model.TimelineItem
import io.element.android.features.messages.impl.timeline.model.event.TimelineItemEncryptedContent
import io.element.android.features.messages.impl.timeline.model.event.TimelineItemRedactedContent
import io.element.android.features.messages.impl.timeline.model.event.TimelineItemStateContent
import io.element.android.features.messages.impl.timeline.model.event.TimelineItemVoiceContent
import io.element.android.features.messages.impl.timeline.model.virtual.TimelineItemLoadingIndicatorModel
import io.element.android.libraries.matrix.api.core.EventId
import io.element.android.libraries.matrix.api.timeline.Timeline
import io.element.android.libraries.voiceplayer.api.VoiceMessage

/**
 * What follows a voice message in a list of timeline items.
 */
sealed interface NextVoiceMessage {
    data class Found(val voiceMessage: VoiceMessage) : NextVoiceMessage

    /** The following items are not loaded yet. */
    data object NotLoaded : NextVoiceMessage
    data object None : NextVoiceMessage
}

/**
 * Finds the voice message following [eventId], in a list of items ordered from the newest to the oldest.
 *
 * Only the items which are not a message to read, like state events or deleted messages, can be between the two voice messages.
 */
fun List<TimelineItem>.findNextVoiceMessage(eventId: EventId): NextVoiceMessage {
    val currentIndex = indexOfFirst { it.isEvent(eventId) }
    for (index in currentIndex - 1 downTo 0) {
        when (val item = get(index)) {
            is TimelineItem.GroupedEvents -> Unit
            is TimelineItem.Virtual -> {
                val model = item.model
                if (model is TimelineItemLoadingIndicatorModel && model.direction == Timeline.PaginationDirection.FORWARDS) {
                    return NextVoiceMessage.NotLoaded
                }
            }
            is TimelineItem.Event -> {
                val content = item.content
                when {
                    content is TimelineItemVoiceContent && item.eventId != null -> return NextVoiceMessage.Found(
                        VoiceMessage(
                            eventId = item.eventId,
                            mediaSource = content.mediaSource,
                            mimeType = content.mimeType,
                            filename = content.filename,
                        )
                    )
                    content is TimelineItemStateContent ||
                        content is TimelineItemRedactedContent ||
                        content is TimelineItemEncryptedContent -> Unit
                    else -> return NextVoiceMessage.None
                }
            }
        }
    }
    return NextVoiceMessage.None
}
