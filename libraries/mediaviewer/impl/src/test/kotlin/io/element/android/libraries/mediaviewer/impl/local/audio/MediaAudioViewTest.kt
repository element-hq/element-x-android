/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

@file:OptIn(ExperimentalTestApi::class)

package io.element.android.libraries.mediaviewer.impl.local.audio

import android.net.Uri
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.bumble.appyx.core.node.LocalNodeTargetVisibility
import com.google.common.truth.Truth.assertThat
import io.element.android.compound.theme.ElementTheme
import io.element.android.libraries.designsystem.components.media.WaveFormSamples
import io.element.android.libraries.mediaviewer.api.MediaInfo
import io.element.android.libraries.mediaviewer.api.anAudioMediaInfo
import io.element.android.libraries.mediaviewer.impl.local.player.ExoPlayerForPreview
import io.element.android.libraries.mediaviewer.impl.local.rememberLocalMediaViewState
import io.element.android.libraries.mediaviewer.test.viewer.aLocalMedia
import io.element.android.tests.testutils.robolectric.RobolectricTest
import io.element.android.tests.testutils.setSafeContent
import org.junit.Test

class MediaAudioViewTest : RobolectricTest() {
    @Test
    fun `an audio file without a waveform shows the filename`() = runAndroidComposeUiTest {
        val info = anAudioMediaInfo(filename = "track.mp3")
        setMediaAudioView(info = info)
        onNodeWithText("track.mp3").assertIsDisplayed()
    }

    @Test
    fun `an audio file with a waveform hides the filename in favour of the waveform`() = runAndroidComposeUiTest {
        val info = anAudioMediaInfo(
            filename = "voice.ogg",
            waveForm = WaveFormSamples.realisticWaveForm,
        )
        setMediaAudioView(info = info)
        onNodeWithText("voice.ogg").assertDoesNotExist()
    }

    @Test
    fun `audio is paused when the view is not displayed`() = runAndroidComposeUiTest {
        setMediaAudioView(isDisplayed = false)
        waitForIdle()
    }

    @Test
    fun `audio is paused when the host node is not visible`() = runAndroidComposeUiTest {
        setMediaAudioView(isTargetVisible = false)
        waitForIdle()
    }

    @Test
    fun `a local media uri is prepared on the player`() = runAndroidComposeUiTest {
        setMediaAudioView(
            info = anAudioMediaInfo(
                filename = "voice.ogg",
                waveForm = WaveFormSamples.realisticWaveForm,
            ),
            localMediaUri = Uri.parse("file://voice.ogg"),
        )
        waitForIdle()
    }

    @Test
    fun `the screen is kept on only while the audio is playing`() = runAndroidComposeUiTest {
        val exoPlayer = FakeExoPlayer()
        lateinit var view: View
        setSafeContent {
            view = LocalView.current
            CompositionLocalProvider(
                LocalInspectionMode provides true,
                LocalNodeTargetVisibility provides true,
            ) {
                ElementTheme {
                    ExoPlayerMediaAudioView(
                        isDisplayed = true,
                        localMediaViewState = rememberLocalMediaViewState(),
                        bottomPaddingInPixels = 0,
                        exoPlayer = exoPlayer,
                        localMedia = null,
                        info = anAudioMediaInfo(),
                        audioFocus = null,
                    )
                }
            }
        }
        runOnIdle { assertThat(view.keepScreenOn).isFalse() }
        runOnUiThread { exoPlayer.simulateIsPlayingChanged(true) }
        runOnIdle { assertThat(view.keepScreenOn).isTrue() }
        runOnUiThread { exoPlayer.simulateIsPlayingChanged(false) }
        runOnIdle { assertThat(view.keepScreenOn).isFalse() }
    }
}

private fun AndroidComposeUiTest<ComponentActivity>.setMediaAudioView(
    info: MediaInfo = anAudioMediaInfo(),
    isDisplayed: Boolean = true,
    isTargetVisible: Boolean = true,
    localMediaUri: Uri? = null,
) {
    setSafeContent {
        CompositionLocalProvider(
            LocalInspectionMode provides true,
            LocalNodeTargetVisibility provides isTargetVisible,
        ) {
            ElementTheme {
                MediaAudioView(
                    localMediaViewState = rememberLocalMediaViewState(),
                    bottomPaddingInPixels = 0,
                    localMedia = localMediaUri?.let { aLocalMedia(uri = it, mediaInfo = info) },
                    info = info,
                    audioFocus = null,
                    isDisplayed = isDisplayed,
                )
            }
        }
    }
}

/**
 * [ExoPlayer] whose playing state is controlled by the test, with all other behavior delegated to [ExoPlayerForPreview].
 */
private class FakeExoPlayer(
    private val delegate: ExoPlayer = ExoPlayerForPreview(),
) : ExoPlayer by delegate {
    private val listeners = mutableListOf<Player.Listener>()
    private var isPlaying = false

    override fun addListener(listener: Player.Listener) {
        listeners.add(listener)
    }

    override fun removeListener(listener: Player.Listener) {
        listeners.remove(listener)
    }

    override fun isPlaying() = isPlaying

    // Kotlin's 'by' delegation does not propagate default methods defined on Java interfaces.
    override fun getAudioSessionId() = delegate.audioSessionId

    fun simulateIsPlayingChanged(isPlaying: Boolean) {
        this.isPlaying = isPlaying
        listeners.forEach { it.onIsPlayingChanged(isPlaying) }
    }
}
