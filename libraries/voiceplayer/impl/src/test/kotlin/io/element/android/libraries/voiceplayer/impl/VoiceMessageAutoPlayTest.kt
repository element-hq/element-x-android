/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

@file:OptIn(ExperimentalCoroutinesApi::class)

package io.element.android.libraries.voiceplayer.impl

import com.google.common.truth.Truth.assertThat
import io.element.android.libraries.core.mimetype.MimeTypes
import io.element.android.libraries.matrix.api.core.EventId
import io.element.android.libraries.matrix.api.media.MediaSource
import io.element.android.libraries.mediaplayer.api.MediaPlayer
import io.element.android.libraries.mediaplayer.test.FakeMediaPlayer
import io.element.android.libraries.voiceplayer.api.VoiceMessage
import io.element.android.libraries.voicerecorder.test.FakeVoiceRecorder
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.io.File
import kotlin.time.Duration.Companion.seconds

private const val CUE = "voice_message_cue"

class VoiceMessageAutoPlayTest {
    private val messageA = aVoiceMessage("A")
    private val messageB = aVoiceMessage("B")
    private val messageC = aVoiceMessage("C")
    private val registry = DefaultVoiceMessagePlaylistRegistry()
    private val playlist = FakeVoiceMessagePlaylist(messageA, messageB, messageC).also { registry.register(it) }

    /** Calling [MediaPlayer.play] again on this player while it is playing reaches the end of the media. */
    private val mediaPlayer = RecordingMediaPlayer(FakeMediaPlayer(fakeTotalDurationMs = 2_000, fakePlayedDurationMs = 1_000))

    private fun finishCurrentMedia() = mediaPlayer.play()

    private val loadedMedia get() = mediaPlayer.state.value.mediaId

    @Test
    fun `voice messages are played one after the other, with a cue only between them`() = runTest {
        // Every media reaches its end immediately
        val mediaPlayer = RecordingMediaPlayer(FakeMediaPlayer(fakeTotalDurationMs = 1_000, fakePlayedDurationMs = 1_000))
        createVoiceMessagePlaybackManager(mediaPlayer = mediaPlayer, playlistRegistry = registry).playPause(messageA)
        settle()
        assertThat(mediaPlayer.media.map { it.first }).containsExactly("\$A", CUE, "\$B", CUE, "\$C").inOrder()
        assertThat(playlist.autoPlayed).containsExactly(messageB.eventId, messageC.eventId).inOrder()
    }

    @Test
    fun `the next voice message starts from where it was stopped`() = runTest {
        val manager = createVoiceMessagePlaybackManager(mediaPlayer = mediaPlayer, playlistRegistry = registry)
        manager.seekTo(messageB.eventId, 700)
        manager.playPause(messageA)
        settle()
        assertThat(loadedMedia).isEqualTo("\$A")
        finishCurrentMedia()
        settle()
        assertThat(loadedMedia).isEqualTo(CUE)
        assertThat(manager.stateOf(messageA.eventId).value.isEnded).isTrue()
        finishCurrentMedia()
        settle()
        assertThat(mediaPlayer.media.last()).isEqualTo("\$B" to 700L)
        assertThat(manager.stateOf(messageB.eventId).value.isPlaying).isTrue()
    }

    @Test
    fun `the auto-play continues after a pause`() = runTest {
        val manager = createVoiceMessagePlaybackManager(mediaPlayer = mediaPlayer, playlistRegistry = registry)
        manager.playPause(messageA)
        settle()
        manager.playPause(messageA)
        settle()
        assertThat(manager.stateOf(messageA.eventId).value.isPlaying).isFalse()
        // The fake player reaches the end when it plays again
        manager.playPause(messageA)
        settle()
        assertThat(loadedMedia).isEqualTo(CUE)
    }

    @Test
    fun `the next voice message is not played if there is no playlist when the user starts the playback`() = runTest {
        registry.unregister(playlist)
        val manager = createVoiceMessagePlaybackManager(mediaPlayer = mediaPlayer, playlistRegistry = registry)
        manager.playPause(messageA)
        settle()
        registry.register(playlist)
        finishCurrentMedia()
        settle()
        assertThat(loadedMedia).isEqualTo("\$A")
    }

    @Test
    fun `the auto-play stops if the playlist is not displayed anymore, but continues if it is displayed again`() = runTest {
        val manager = createVoiceMessagePlaybackManager(mediaPlayer = mediaPlayer, playlistRegistry = registry)
        manager.playPause(messageA)
        settle()
        registry.unregister(playlist)
        settle()
        registry.register(playlist)
        finishCurrentMedia()
        settle()
        finishCurrentMedia()
        settle()
        assertThat(loadedMedia).isEqualTo("\$B")
        registry.unregister(playlist)
        finishCurrentMedia()
        settle()
        assertThat(loadedMedia).isEqualTo("\$B")
    }

    @Test
    fun `a voice message received or deleted during the playback is taken into account`() = runTest {
        playlist.items.value = listOf(messageA)
        createVoiceMessagePlaybackManager(mediaPlayer = mediaPlayer, playlistRegistry = registry).playPause(messageA)
        settle()
        playlist.items.value = listOf(messageA, messageB, messageC)
        finishCurrentMedia()
        settle()
        assertThat(loadedMedia).isEqualTo(CUE)
        // Deleted during the cue
        playlist.items.value = listOf(messageA, messageC)
        finishCurrentMedia()
        settle()
        assertThat(loadedMedia).isEqualTo("\$C")
    }

    @Test
    fun `a voice message received after the end is not played`() = runTest {
        playlist.items.value = listOf(messageA)
        createVoiceMessagePlaybackManager(mediaPlayer = mediaPlayer, playlistRegistry = registry).playPause(messageA)
        settle()
        finishCurrentMedia()
        settle()
        playlist.items.value = listOf(messageA, messageB)
        settle()
        assertThat(loadedMedia).isEqualTo("\$A")
    }

    @Test
    fun `the auto-play stops if the next voice message cannot be downloaded`() = runTest {
        val manager = createVoiceMessagePlaybackManager(
            mediaPlayer = mediaPlayer,
            playlistRegistry = registry,
            voiceMessageMediaRepoFactory = { source, _, _ ->
                FakeVoiceMessageMediaRepo().apply { shouldFail = source == messageB.mediaSource }
            },
        )
        manager.playPause(messageA)
        settle()
        finishCurrentMedia()
        settle()
        finishCurrentMedia()
        settle()
        assertThat(manager.stateOf(messageB.eventId).value.preparation.isFailure()).isTrue()
        assertThat(mediaPlayer.media.map { it.first }).containsExactly("\$A", CUE).inOrder()
        assertThat(playlist.autoPlayed).isEmpty()
    }

    @Test
    fun `the auto-play stops when a recording starts`() = runTest {
        val voiceRecorder = FakeVoiceRecorder(startRecordResult = {})
        val manager = createVoiceMessagePlaybackManager(mediaPlayer = mediaPlayer, playlistRegistry = registry, voiceRecorder = voiceRecorder)
        manager.playPause(messageA)
        settle()
        voiceRecorder.startRecord()
        settle()
        finishCurrentMedia()
        settle()
        assertThat(loadedMedia).isEqualTo("\$A")
    }

    @Test
    fun `the auto-play stops when the cue is interrupted`() = runTest {
        createVoiceMessagePlaybackManager(mediaPlayer = mediaPlayer, playlistRegistry = registry).playPause(messageA)
        settle()
        finishCurrentMedia()
        settle()
        // For instance when the audio focus is lost
        mediaPlayer.pause()
        settle()
        assertThat(loadedMedia).isEqualTo(CUE)
        assertThat(playlist.autoPlayed).isEmpty()
    }

    @Test
    fun `the cue is always played at normal speed`() = runTest {
        val store = InMemoryVoicePlayerStore(defaultPlaybackSpeedIndex = 2)
        createVoiceMessagePlaybackManager(mediaPlayer = mediaPlayer, playlistRegistry = registry, voicePlayerStore = store).playPause(messageA)
        settle()
        assertThat(mediaPlayer.speed).isEqualTo(2f)
        finishCurrentMedia()
        settle()
        assertThat(loadedMedia).isEqualTo(CUE)
        assertThat(mediaPlayer.speed).isEqualTo(1f)
        // The user changes the speed during the cue
        store.setPlayBackSpeedIndex(1)
        settle()
        assertThat(mediaPlayer.speed).isEqualTo(1f)
        finishCurrentMedia()
        settle()
        assertThat(loadedMedia).isEqualTo("\$B")
        assertThat(mediaPlayer.speed).isEqualTo(1.5f)
    }

    @Test
    fun `the playback speed is restored when the cue is interrupted`() = runTest {
        val store = InMemoryVoicePlayerStore(defaultPlaybackSpeedIndex = 2)
        createVoiceMessagePlaybackManager(mediaPlayer = mediaPlayer, playlistRegistry = registry, voicePlayerStore = store).playPause(messageA)
        settle()
        finishCurrentMedia()
        settle()
        assertThat(mediaPlayer.speed).isEqualTo(1f)
        mediaPlayer.pause()
        settle()
        assertThat(mediaPlayer.speed).isEqualTo(2f)
    }

    @Test
    fun `only the next voice message is downloaded ahead of time, and only once`() = runTest {
        val downloads = mutableListOf<MediaSource>()
        val downloadB = CompletableDeferred<Unit>()
        createVoiceMessagePlaybackManager(
            mediaPlayer = mediaPlayer,
            playlistRegistry = registry,
            voiceMessageMediaRepoFactory = { source, _, _ ->
                object : VoiceMessageMediaRepo {
                    override suspend fun getMediaFile(): Result<File> {
                        downloads.add(source)
                        if (source == messageB.mediaSource) downloadB.await()
                        return Result.success(File(""))
                    }
                }
            },
        ).playPause(messageA)
        settle()
        assertThat(downloads).containsExactly(messageA.mediaSource, messageB.mediaSource).inOrder()
        finishCurrentMedia()
        settle()
        finishCurrentMedia()
        settle()
        // Still waiting for the same download
        assertThat(downloads).hasSize(2)
        downloadB.complete(Unit)
        settle()
        assertThat(loadedMedia).isEqualTo("\$B")
    }

    @Test
    fun `a voice message requested by the user has priority over the next one`() = runTest {
        val downloadC = CompletableDeferred<Unit>()
        val manager = createVoiceMessagePlaybackManager(
            mediaPlayer = mediaPlayer,
            playlistRegistry = registry,
            voiceMessageMediaRepoFactory = { source, _, _ ->
                object : VoiceMessageMediaRepo {
                    override suspend fun getMediaFile(): Result<File> {
                        if (source == messageC.mediaSource) downloadC.await()
                        return Result.success(File(""))
                    }
                }
            },
        )
        manager.playPause(messageA)
        settle()
        manager.playPause(messageC)
        settle()
        // A ends while C is being downloaded
        finishCurrentMedia()
        settle()
        assertThat(loadedMedia).isEqualTo("\$A")
        downloadC.complete(Unit)
        settle()
        assertThat(mediaPlayer.media.map { it.first }).containsExactly("\$A", "\$C").inOrder()
        assertThat(manager.stateOf(messageC.eventId).value.isPlaying).isTrue()
    }
}

private fun TestScope.settle() {
    advanceTimeBy(5.seconds)
    runCurrent()
}

private fun aVoiceMessage(id: String) = VoiceMessage(
    eventId = EventId("\$$id"),
    mediaSource = MediaSource("mxc://matrix.org/$id"),
    mimeType = MimeTypes.Ogg,
    filename = "voice.ogg",
)

private class RecordingMediaPlayer(private val delegate: MediaPlayer) : MediaPlayer by delegate {
    /** The id and the start position of the media which have been loaded. */
    val media = mutableListOf<Pair<String, Long>>()
    var speed = 1f
        private set

    override fun setPlaybackSpeed(speed: Float) {
        this.speed = speed
        delegate.setPlaybackSpeed(speed)
    }

    override suspend fun setMedia(uri: String, mediaId: String, mimeType: String, startPositionMs: Long): MediaPlayer.State {
        media.add(mediaId to startPositionMs)
        return delegate.setMedia(uri, mediaId, mimeType, startPositionMs)
    }
}
