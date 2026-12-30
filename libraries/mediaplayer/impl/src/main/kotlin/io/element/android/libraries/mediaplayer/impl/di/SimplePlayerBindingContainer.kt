/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.mediaplayer.impl.di

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.ExperimentalApi
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import dev.zacsweers.metro.BindingContainer
import dev.zacsweers.metro.ContributesTo
import dev.zacsweers.metro.Provides
import io.element.android.libraries.di.RoomScope
import io.element.android.libraries.di.annotations.ApplicationContext
import io.element.android.libraries.mediaplayer.impl.DefaultSimplePlayer
import io.element.android.libraries.mediaplayer.impl.SimplePlayer

@ContributesTo(RoomScope::class)
@BindingContainer
object SimplePlayerBindingContainer {
    @OptIn(ExperimentalApi::class, UnstableApi::class)
    @Provides
    fun providesSimplePlayer(
        @ApplicationContext context: Context,
    ): SimplePlayer = DefaultSimplePlayer(
        ExoPlayer.Builder(context)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            // Dynamic scheduling makes the current position stale, so the playback cursor jumps.
            // TODO Remove once media3 contains the fix for https://github.com/androidx/media/issues/3286
            .experimentalSetDynamicSchedulingEnabled(false)
            .build()
    )
}
