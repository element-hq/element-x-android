/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

@file:OptIn(ExperimentalCoroutinesApi::class)

package io.element.android.libraries.voiceplayer.impl

import com.google.common.truth.Truth.assertThat
import io.element.android.libraries.architecture.AsyncData
import io.element.android.libraries.core.mimetype.MimeTypes
import io.element.android.libraries.matrix.api.core.EventId
import io.element.android.libraries.matrix.api.media.MediaSource
import io.element.android.libraries.matrix.test.AN_EVENT_ID
import io.element.android.libraries.matrix.test.AN_EVENT_ID_2
import io.element.android.libraries.mediaplayer.api.MediaPlayer
import io.element.android.libraries.mediaplayer.test.FakeMediaPlayer
import io.element.android.libraries.voiceplayer.api.VoiceMessage
import io.element.android.libraries.voiceplayer.api.VoiceMessageException
import io.element.android.libraries.voiceplayer.api.VoiceMessagePlaylistRegistry
import io.element.android.libraries.voicerecorder.api.VoiceRecorder
import io.element.android.libraries.voicerecorder.api.VoiceRecorderState
import io.element.android.libraries.voicerecorder.test.FakeVoiceRecorder
import io.element.android.services.analytics.api.AnalyticsService
import io.element.android.services.analytics.test.FakeAnalyticsService
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.slot
import io.mockk.spyk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Test
import java.io.File
import java.net.URI
import kotlin.time.Duration.Companion.seconds

class DefaultVoiceMessagePlaybackManagerTest {
    @Test
    fun `initial state`() = runTest {
        val manager = createVoiceMessagePlaybackManager()
        assertThat(manager.stateOf(AN_EVENT_ID).value).isEqualTo(VoiceMessagePlaybackManager.State.Initial)
    }

    @Test
    fun `play downloads and plays`() = runTest {
        val manager = createVoiceMessagePlaybackManager()
        manager.playPause(aVoiceMessage())
        runCurrent()
        assertThat(manager.stateOf(AN_EVENT_ID).value.preparation.isLoading()).isTrue()
        settle()
        assertThat(manager.stateOf(AN_EVENT_ID).value).isEqualTo(
            VoiceMessagePlaybackManager.State(
                preparation = AsyncData.Success(Unit),
                isReady = true,
                isPlaying = true,
                isEnded = false,
                currentPosition = 1_000,
                duration = 10_000,
            )
        )
    }

    @Test
    fun `play passes a file URI for servers with and without a port`() = runTest {
        for (server in listOf("matrix.example:8449", "matrix.example")) {
            val file = File("/cache/temp/voice/$server/exampleMediaId")
            val mediaPlayer = spyk(FakeMediaPlayer())
            val manager = createVoiceMessagePlaybackManager(
                mediaPlayer = mediaPlayer,
                voiceMessageMediaRepoFactory = { _, _, _ -> aRepo { Result.success(file) } },
            )
            manager.playPause(aVoiceMessage())
            settle()
            val uri = slot<String>()
            coVerify { mediaPlayer.setMedia(capture(uri), any(), MimeTypes.Ogg, any()) }
            assertThat(uri.captured).startsWith("file:")
            assertThat(File(URI(uri.captured))).isEqualTo(file.absoluteFile)
        }
    }

    @Test
    fun `play fails when the download fails, and can be retried`() = runTest {
        val analyticsService = FakeAnalyticsService()
        val repo = FakeVoiceMessageMediaRepo().apply { shouldFail = true }
        val manager = createVoiceMessagePlaybackManager(
            voiceMessageMediaRepoFactory = { _, _, _ -> repo },
            analyticsService = analyticsService,
        )
        manager.playPause(aVoiceMessage())
        settle()
        assertThat(manager.stateOf(AN_EVENT_ID).value.preparation.isFailure()).isTrue()
        assertThat(analyticsService.trackedErrors.single()).isInstanceOf(VoiceMessageException.PlayMessageError::class.java)
        repo.shouldFail = false
        manager.playPause(aVoiceMessage())
        settle()
        assertThat(manager.stateOf(AN_EVENT_ID).value.isPlaying).isTrue()
    }

    @Test
    fun `play fails when the player does not load the media in time`() = runTest {
        val mediaPlayer = spyk(FakeMediaPlayer())
        coEvery { mediaPlayer.setMedia(any(), any(), any(), any()) } coAnswers { withTimeout(1.seconds) { awaitCancellation() } }
        val manager = createVoiceMessagePlaybackManager(mediaPlayer = mediaPlayer)
        manager.playPause(aVoiceMessage())
        settle()
        val preparation = manager.stateOf(AN_EVENT_ID).value.preparation
        assertThat(preparation.errorOrNull()?.cause).isInstanceOf(TimeoutCancellationException::class.java)
    }

    @Test
    fun `play is ignored while a voice message is being recorded`() = runTest {
        val voiceRecorder = FakeVoiceRecorder(startRecordResult = {})
        val manager = createVoiceMessagePlaybackManager(voiceRecorder = voiceRecorder)
        // Simulate the media being downloaded while the user starts recording a voice message.
        manager.playPause(aVoiceMessage())
        voiceRecorder.startRecord()
        assertThat(voiceRecorder.state.value).isInstanceOf(VoiceRecorderState.Recording::class.java)
        settle()
        val state = manager.stateOf(AN_EVENT_ID).value
        assertThat(state.isReady).isTrue()
        assertThat(state.isPlaying).isFalse()
    }

    @Test
    fun `pause then play resumes`() = runTest {
        val manager = createVoiceMessagePlaybackManager()
        manager.playPause(aVoiceMessage())
        settle()
        manager.playPause(aVoiceMessage())
        settle()
        manager.stateOf(AN_EVENT_ID).value.let {
            assertThat(it.isPlaying).isFalse()
            assertThat(it.currentPosition).isEqualTo(1_000)
        }
        manager.playPause(aVoiceMessage())
        settle()
        manager.stateOf(AN_EVENT_ID).value.let {
            assertThat(it.isPlaying).isTrue()
            assertThat(it.currentPosition).isEqualTo(2_000)
        }
    }

    @Test
    fun `a voice message plays again from the start after it and another one are finished`() = runTest {
        val mediaPlayer = spyk(FakeMediaPlayer(fakeTotalDurationMs = 1_000, fakePlayedDurationMs = 1_000))
        val manager = createVoiceMessagePlaybackManager(mediaPlayer = mediaPlayer)
        for (eventId in listOf(AN_EVENT_ID, AN_EVENT_ID_2, AN_EVENT_ID)) {
            manager.playPause(aVoiceMessage(eventId))
            settle()
            manager.stateOf(eventId).value.let {
                assertThat(it.isReady).isFalse()
                assertThat(it.isPlaying).isFalse()
                assertThat(it.isEnded).isTrue()
                assertThat(it.currentPosition).isEqualTo(1_000)
                assertThat(it.duration).isEqualTo(1_000)
            }
        }
        coVerify(exactly = 2) { mediaPlayer.setMedia(any(), AN_EVENT_ID.value, any(), 0) }
    }

    @Test
    fun `seek before play sets the start position`() = runTest {
        val manager = createVoiceMessagePlaybackManager()
        manager.seekTo(AN_EVENT_ID, 2_000)
        assertThat(manager.stateOf(AN_EVENT_ID).value).isEqualTo(VoiceMessagePlaybackManager.State.Initial.copy(currentPosition = 2_000))
        manager.playPause(aVoiceMessage())
        settle()
        assertThat(manager.stateOf(AN_EVENT_ID).value.currentPosition).isEqualTo(3_000)
    }

    @Test
    fun `seek while playing`() = runTest {
        val manager = createVoiceMessagePlaybackManager()
        manager.playPause(aVoiceMessage())
        settle()
        manager.seekTo(AN_EVENT_ID, 5_000)
        settle()
        manager.stateOf(AN_EVENT_ID).value.let {
            assertThat(it.isPlaying).isTrue()
            assertThat(it.currentPosition).isEqualTo(5_000)
        }
    }

    @Test
    fun `the position is kept when another voice message is played, even if the state is not observed`() = runTest {
        val manager = createVoiceMessagePlaybackManager()
        manager.playPause(aVoiceMessage())
        settle()
        manager.playPause(aVoiceMessage(AN_EVENT_ID_2))
        settle()
        manager.stateOf(AN_EVENT_ID).value.let {
            assertThat(it.isReady).isFalse()
            assertThat(it.isPlaying).isFalse()
            assertThat(it.currentPosition).isEqualTo(1_000)
        }
        assertThat(manager.stateOf(AN_EVENT_ID_2).value.isPlaying).isTrue()
        manager.playPause(aVoiceMessage())
        settle()
        assertThat(manager.stateOf(AN_EVENT_ID).value.currentPosition).isEqualTo(2_000)
        assertThat(manager.stateOf(AN_EVENT_ID_2).value.isPlaying).isFalse()
    }

    @Test
    fun `playing a voice message cancels the download of the previous one`() = runTest {
        val firstDownload = CompletableDeferred<Result<File>>()
        val firstSource = MediaSource("mxc://matrix.org/first")
        val analyticsService = FakeAnalyticsService()
        val manager = createVoiceMessagePlaybackManager(
            voiceMessageMediaRepoFactory = { source, _, _ ->
                aRepo { if (source == firstSource) firstDownload.await() else Result.success(File("")) }
            },
            analyticsService = analyticsService,
        )
        manager.playPause(aVoiceMessage(mediaSource = firstSource))
        settle()
        assertThat(manager.stateOf(AN_EVENT_ID).value.preparation.isLoading()).isTrue()
        manager.playPause(aVoiceMessage(AN_EVENT_ID_2))
        firstDownload.complete(Result.success(File("")))
        settle()
        assertThat(manager.stateOf(AN_EVENT_ID).value).isEqualTo(VoiceMessagePlaybackManager.State.Initial)
        assertThat(manager.stateOf(AN_EVENT_ID_2).value.isPlaying).isTrue()
        assertThat(analyticsService.trackedErrors).isEmpty()
    }

    @Test
    fun `the playback speed is applied without any voice message displayed`() = runTest {
        val mediaPlayer = spyk(FakeMediaPlayer())
        val store = InMemoryVoicePlayerStore(defaultPlaybackSpeedIndex = 1)
        createVoiceMessagePlaybackManager(mediaPlayer = mediaPlayer, voicePlayerStore = store)
        settle()
        verify { mediaPlayer.setPlaybackSpeed(1.5f) }
        store.setPlayBackSpeedIndex(2)
        settle()
        verify { mediaPlayer.setPlaybackSpeed(2f) }
    }

    @Test
    fun `other media loaded in the player are ignored`() = runTest {
        val mediaPlayer = FakeMediaPlayer()
        val manager = createVoiceMessagePlaybackManager(mediaPlayer = mediaPlayer)
        manager.playPause(aVoiceMessage())
        settle()
        // The composer plays the preview of a recording
        mediaPlayer.setMedia(uri = "file.ogg", mediaId = "file.ogg", mimeType = MimeTypes.Ogg)
        mediaPlayer.play()
        mediaPlayer.seekTo(7_000)
        settle()
        manager.stateOf(AN_EVENT_ID).value.let {
            assertThat(it.isReady).isFalse()
            assertThat(it.isPlaying).isFalse()
            assertThat(it.currentPosition).isEqualTo(1_000)
        }
    }
}

/** Unlike `advanceUntilIdle`, this also runs the tasks of the background scope. */
private fun TestScope.settle() {
    advanceTimeBy(5.seconds)
    runCurrent()
}

private fun aRepo(getMediaFile: suspend () -> Result<File>) = object : VoiceMessageMediaRepo {
    override suspend fun getMediaFile() = getMediaFile.invoke()
}

private fun aVoiceMessage(
    eventId: EventId = AN_EVENT_ID,
    mediaSource: MediaSource = MediaSource("mxc://matrix.org/1234567890abcdefg"),
) = VoiceMessage(
    eventId = eventId,
    mediaSource = mediaSource,
    mimeType = MimeTypes.Ogg,
    filename = "someBody.ogg",
)

internal fun TestScope.createVoiceMessagePlaybackManager(
    mediaPlayer: MediaPlayer = FakeMediaPlayer(),
    voiceRecorder: VoiceRecorder = FakeVoiceRecorder(),
    voiceMessageMediaRepoFactory: VoiceMessageMediaRepo.Factory = VoiceMessageMediaRepo.Factory { _, _, _ -> FakeVoiceMessageMediaRepo() },
    analyticsService: AnalyticsService = FakeAnalyticsService(),
    voicePlayerStore: VoicePlayerStore = InMemoryVoicePlayerStore(),
    playlistRegistry: VoiceMessagePlaylistRegistry = DefaultVoiceMessagePlaylistRegistry(),
) = DefaultVoiceMessagePlaybackManager(
    mediaPlayer = mediaPlayer,
    voiceRecorder = voiceRecorder,
    voiceMessageMediaRepoFactory = voiceMessageMediaRepoFactory,
    analyticsService = analyticsService,
    voicePlayerStore = voicePlayerStore,
    playlistRegistry = playlistRegistry,
    cueProvider = { "cue" },
    roomCoroutineScope = backgroundScope,
)
