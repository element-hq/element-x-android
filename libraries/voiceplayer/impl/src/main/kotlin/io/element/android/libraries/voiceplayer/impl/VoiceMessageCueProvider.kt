/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.voiceplayer.impl

import android.content.ContentResolver
import android.content.Context
import dev.zacsweers.metro.ContributesBinding
import io.element.android.libraries.di.RoomScope
import io.element.android.libraries.di.annotations.ApplicationContext

/**
 * Provides the short sound played between two consecutive voice messages.
 */
fun interface VoiceMessageCueProvider {
    fun getUri(): String
}

@ContributesBinding(RoomScope::class)
class DefaultVoiceMessageCueProvider(
    @ApplicationContext private val context: Context,
) : VoiceMessageCueProvider {
    // TODO Replace this placeholder by the sound provided by the design team
    override fun getUri() = "${ContentResolver.SCHEME_ANDROID_RESOURCE}://${context.packageName}/${R.raw.voice_message_cue}"
}
