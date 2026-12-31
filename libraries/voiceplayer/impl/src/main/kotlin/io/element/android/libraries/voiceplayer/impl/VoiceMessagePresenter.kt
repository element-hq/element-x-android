/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2024, 2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.voiceplayer.impl

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import io.element.android.libraries.architecture.AsyncData
import io.element.android.libraries.architecture.Presenter
import io.element.android.libraries.ui.utils.time.formatShort
import io.element.android.libraries.voiceplayer.api.VoiceMessage
import io.element.android.libraries.voiceplayer.api.VoiceMessageEvent
import io.element.android.libraries.voiceplayer.api.VoiceMessageState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

class VoiceMessagePresenter(
    private val voicePlayerStore: VoicePlayerStore,
    private val playbackManager: VoiceMessagePlaybackManager,
    private val voiceMessage: VoiceMessage?,
    private val duration: Duration,
) : Presenter<VoiceMessageState> {
    @Composable
    override fun present(): VoiceMessageState {
        val localCoroutineScope = rememberCoroutineScope()
        val playerState by remember {
            voiceMessage?.let { playbackManager.stateOf(it.eventId) } ?: MutableStateFlow(VoiceMessagePlaybackManager.State.Initial)
        }.collectAsState()

        val playbackSpeedIndex by voicePlayerStore.playBackSpeedIndex().collectAsState(0)

        val buttonType by remember {
            derivedStateOf {
                when {
                    voiceMessage == null -> VoiceMessageState.ButtonType.Disabled
                    playerState.isPlaying -> VoiceMessageState.ButtonType.Pause
                    playerState.preparation is AsyncData.Loading -> VoiceMessageState.ButtonType.Downloading
                    playerState.preparation is AsyncData.Failure -> VoiceMessageState.ButtonType.Retry
                    else -> VoiceMessageState.ButtonType.Play
                }
            }
        }
        val duration by remember {
            derivedStateOf { playerState.duration ?: duration.inWholeMilliseconds }
        }
        val progress by remember {
            derivedStateOf {
                playerState.currentPosition / duration.toFloat()
            }
        }
        val time by remember {
            derivedStateOf {
                when {
                    playerState.isReady && !playerState.isEnded -> playerState.currentPosition
                    playerState.currentPosition > 0 -> playerState.currentPosition
                    else -> duration
                }.milliseconds.formatShort()
            }
        }
        // Show the cursor as soon as there is a progress drawn on the waveform: once playback has started (including when it
        // has ended), or after a seek before the first playback.
        val showCursor by remember {
            derivedStateOf {
                !playerState.preparation.isUninitialized() || playerState.currentPosition > 0
            }
        }

        fun handleEvent(event: VoiceMessageEvent) {
            when (event) {
                is VoiceMessageEvent.PlayPause -> {
                    voiceMessage?.let { playbackManager.playPause(it) }
                }
                is VoiceMessageEvent.Seek -> {
                    voiceMessage?.let { playbackManager.seekTo(it.eventId, (event.percentage * duration).toLong()) }
                }
                is VoiceMessageEvent.ChangePlaybackSpeed -> localCoroutineScope.launch {
                    voicePlayerStore.setPlayBackSpeedIndex(
                        (playbackSpeedIndex + 1) % VoicePlayerConfig.availablePlaybackSpeeds.size
                    )
                }
            }
        }

        return VoiceMessageState(
            buttonType = buttonType,
            progress = progress,
            time = time,
            showCursor = showCursor,
            isPlaying = playerState.isPlaying,
            playbackSpeed = VoicePlayerConfig.availablePlaybackSpeeds[playbackSpeedIndex],
            durationMs = duration,
            eventSink = ::handleEvent,
        )
    }
}
