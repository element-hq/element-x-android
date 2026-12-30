/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.timeline

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import io.element.android.features.messages.impl.timeline.model.TimelineItem
import io.element.android.libraries.designsystem.utils.animateScrollToItemIfNotFullyVisible
import io.element.android.libraries.matrix.api.core.EventId
import kotlinx.collections.immutable.ImmutableList

/**
 * Makes the voice message [eventId] fully visible when it is auto-played.
 */
@Composable
internal fun ScrollToAutoPlayedEventEffect(
    eventId: EventId?,
    timelineItems: ImmutableList<TimelineItem>,
    lazyListState: LazyListState,
    onEventRender: () -> Unit,
) {
    val latestTimelineItems by rememberUpdatedState(timelineItems)
    val latestOnEventRender by rememberUpdatedState(onEventRender)
    LaunchedEffect(eventId) {
        if (eventId == null) return@LaunchedEffect
        val index = latestTimelineItems.indexOfFirst { it.isEvent(eventId) }
        if (index != -1) {
            lazyListState.animateScrollToItemIfNotFullyVisible(index)
        }
        latestOnEventRender()
    }
}
