/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.mediaplayer.impl

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink

/**
 * An [AudioSink] able to play very short sounds.
 *
 * The player decodes the beginning of the media before it is asked to play. If the sound is short enough to be fully decoded at this point, the
 * default [AudioSink] handles the end of the stream immediately, and then never starts the underlying audio track: nothing can be heard.
 * To avoid that, wait for the playback to be started before handling the end of the stream. The renderer calls [playToEndOfStream] repeatedly.
 */
@OptIn(UnstableApi::class)
class ShortSoundAudioSink(
    sink: AudioSink,
) : ForwardingAudioSink(sink) {
    private var isPlaying = false
    private var isEndOfStreamDelayed = false

    override fun play() {
        isPlaying = true
        isEndOfStreamDelayed = false
        super.play()
    }

    override fun pause() {
        isPlaying = false
        super.pause()
    }

    override fun playToEndOfStream() {
        if (isPlaying) {
            super.playToEndOfStream()
        } else {
            isEndOfStreamDelayed = true
        }
    }

    // The remaining data may still be in the audio processors, which the default implementation ignores. The player would then never be ready.
    override fun hasPendingData(): Boolean = isEndOfStreamDelayed || super.hasPendingData()

    override fun flush() {
        isEndOfStreamDelayed = false
        super.flush()
    }

    override fun reset() {
        isPlaying = false
        isEndOfStreamDelayed = false
        super.reset()
    }
}

/**
 * A [DefaultRenderersFactory] using [ShortSoundAudioSink].
 */
@OptIn(UnstableApi::class)
class ShortSoundRenderersFactory(context: Context) : DefaultRenderersFactory(context) {
    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioOutputPlaybackParams: Boolean,
    ): AudioSink? {
        return super.buildAudioSink(context, enableFloatOutput, enableAudioOutputPlaybackParams)?.let(::ShortSoundAudioSink)
    }
}
