/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.voiceplayer.impl

import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.SingleIn
import io.element.android.libraries.di.RoomScope
import io.element.android.libraries.voiceplayer.api.VoiceMessagePlaylist
import io.element.android.libraries.voiceplayer.api.VoiceMessagePlaylistRegistry

@SingleIn(RoomScope::class)
@ContributesBinding(RoomScope::class)
class DefaultVoiceMessagePlaylistRegistry : VoiceMessagePlaylistRegistry {
    // There can be more than one item during the transition between two screens
    private val playlists = mutableListOf<VoiceMessagePlaylist>()

    override val displayedPlaylist: VoiceMessagePlaylist?
        get() = playlists.lastOrNull()

    override fun register(playlist: VoiceMessagePlaylist) {
        playlists.add(playlist)
    }

    override fun unregister(playlist: VoiceMessagePlaylist) {
        playlists.remove(playlist)
    }
}
