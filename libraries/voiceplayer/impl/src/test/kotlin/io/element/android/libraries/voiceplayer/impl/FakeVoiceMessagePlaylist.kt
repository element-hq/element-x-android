/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.voiceplayer.impl

import io.element.android.libraries.matrix.api.core.EventId
import io.element.android.libraries.voiceplayer.api.VoiceMessage
import io.element.android.libraries.voiceplayer.api.VoiceMessagePlaylist
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/**
 * @param voiceMessages the voice messages of the playlist, from the oldest to the newest.
 */
class FakeVoiceMessagePlaylist(
    vararg voiceMessages: VoiceMessage,
) : VoiceMessagePlaylist {
    val items = MutableStateFlow(voiceMessages.toList())
    val autoPlayed = mutableListOf<EventId>()

    private fun List<VoiceMessage>.next(eventId: EventId) = getOrNull(indexOfFirst { it.eventId == eventId } + 1)

    override fun nextFlow(eventId: EventId): Flow<VoiceMessage?> = items.map { it.next(eventId) }

    override suspend fun findNext(eventId: EventId): VoiceMessage? = items.value.next(eventId)

    override fun onAutoPlay(eventId: EventId) {
        autoPlayed.add(eventId)
    }
}
