/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.voiceplayer.api

import io.element.android.libraries.matrix.api.core.EventId
import kotlinx.coroutines.flow.Flow

/**
 * A displayed list of voice messages, which are played one after the other once the user has started one of them.
 */
interface VoiceMessagePlaylist {
    /**
     * The voice message following [eventId] among the items already loaded, or `null` if there is none. Used to download it ahead of time.
     */
    fun nextFlow(eventId: EventId): Flow<VoiceMessage?>

    /**
     * Returns the voice message to play after [eventId], or `null` if the playback must stop. It can load more items if necessary.
     */
    suspend fun findNext(eventId: EventId): VoiceMessage?

    /**
     * Called when the voice message [eventId] starts without any action from the user.
     */
    fun onAutoPlay(eventId: EventId)
}

/**
 * Knows which [VoiceMessagePlaylist] is currently displayed.
 */
interface VoiceMessagePlaylistRegistry {
    /**
     * The playlist currently displayed, or `null` if there is none.
     */
    val displayedPlaylist: VoiceMessagePlaylist?

    fun register(playlist: VoiceMessagePlaylist)
    fun unregister(playlist: VoiceMessagePlaylist)
}
