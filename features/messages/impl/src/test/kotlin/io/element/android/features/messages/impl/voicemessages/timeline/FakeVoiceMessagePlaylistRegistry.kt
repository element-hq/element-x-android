/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.voicemessages.timeline

import io.element.android.libraries.voiceplayer.api.VoiceMessagePlaylist
import io.element.android.libraries.voiceplayer.api.VoiceMessagePlaylistRegistry

class FakeVoiceMessagePlaylistRegistry : VoiceMessagePlaylistRegistry {
    override var displayedPlaylist: VoiceMessagePlaylist? = null
        private set

    override fun register(playlist: VoiceMessagePlaylist) {
        displayedPlaylist = playlist
    }

    override fun unregister(playlist: VoiceMessagePlaylist) {
        displayedPlaylist = null
    }
}
