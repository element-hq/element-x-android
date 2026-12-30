/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.mediaplayer.impl

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import com.google.common.truth.Truth.assertThat
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import org.junit.Test

@OptIn(UnstableApi::class)
class ShortSoundAudioSinkTest {
    private val delegate = mockk<AudioSink>(relaxed = true) {
        every { hasPendingData() } returns false
    }
    private val sink = ShortSoundAudioSink(delegate)

    @Test
    fun `the end of the stream is handled only once the playback is started`() {
        sink.playToEndOfStream()
        verify(exactly = 0) { delegate.playToEndOfStream() }
        sink.play()
        sink.playToEndOfStream()
        verifyOrder {
            delegate.play()
            delegate.playToEndOfStream()
        }
    }

    @Test
    fun `the sink has pending data while the end of the stream is delayed`() {
        assertThat(sink.hasPendingData()).isFalse()
        sink.playToEndOfStream()
        assertThat(sink.hasPendingData()).isTrue()
        sink.play()
        assertThat(sink.hasPendingData()).isFalse()
    }

    @Test
    fun `the end of the stream is delayed when the playback is paused`() {
        sink.play()
        sink.pause()
        sink.playToEndOfStream()
        verify(exactly = 0) { delegate.playToEndOfStream() }
    }

    @Test
    fun `flush and reset clear the delayed end of the stream`() {
        for (clear in listOf(sink::flush, sink::reset)) {
            sink.playToEndOfStream()
            assertThat(sink.hasPendingData()).isTrue()
            clear()
            assertThat(sink.hasPendingData()).isFalse()
        }
    }
}
