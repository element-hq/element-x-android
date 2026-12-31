/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.voiceplayer.impl

import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.SingleIn
import io.element.android.libraries.architecture.AsyncData
import io.element.android.libraries.core.extensions.mapCatchingExceptions
import io.element.android.libraries.core.mimetype.MimeTypes
import io.element.android.libraries.di.RoomScope
import io.element.android.libraries.di.annotations.RoomCoroutineScope
import io.element.android.libraries.matrix.api.core.EventId
import io.element.android.libraries.mediaplayer.api.MediaPlayer
import io.element.android.libraries.voiceplayer.api.VoiceMessage
import io.element.android.libraries.voiceplayer.api.VoiceMessageException
import io.element.android.libraries.voiceplayer.api.VoiceMessagePlaylist
import io.element.android.libraries.voiceplayer.api.VoiceMessagePlaylistRegistry
import io.element.android.libraries.voicerecorder.api.VoiceRecorder
import io.element.android.libraries.voicerecorder.api.VoiceRecorderState
import io.element.android.services.analytics.api.AnalyticsService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import timber.log.Timber
import java.io.File

/**
 * Plays the voice messages of a room, one at a time, and holds the playback state of each of them.
 *
 * When a voice message ends, the next one of the displayed [VoiceMessagePlaylist] is played, if any.
 *
 * It does not depend on the voice messages being displayed. It must be used from the main thread.
 */
interface VoiceMessagePlaybackManager {
    /**
     * The playback state of the voice message carried by the event [eventId].
     */
    fun stateOf(eventId: EventId): StateFlow<State>

    /**
     * Pauses [voiceMessage] if it is playing, else plays it from its current position, after having downloaded it if necessary.
     */
    fun playPause(voiceMessage: VoiceMessage)

    /**
     * Seeks to a specific position. If the voice message is not loaded in the player, it will start from this position when played.
     *
     * @param eventId The event carrying the voice message.
     * @param positionMs The position in milliseconds.
     */
    fun seekTo(eventId: EventId, positionMs: Long)

    /**
     * @property preparation The progress of the last request to load the voice message in the player, which includes downloading it.
     * @property isReady Whether the voice message is loaded and can be played immediately.
     * @property isPlaying Whether the voice message is currently playing.
     * @property isEnded Whether the end of the voice message has been reached.
     * @property currentPosition The elapsed time in milliseconds.
     * @property duration The duration reported by the player in milliseconds, if available.
     */
    data class State(
        val preparation: AsyncData<Unit>,
        val isReady: Boolean,
        val isPlaying: Boolean,
        val isEnded: Boolean,
        val currentPosition: Long,
        val duration: Long?,
    ) {
        companion object {
            val Initial = State(
                preparation = AsyncData.Uninitialized,
                isReady = false,
                isPlaying = false,
                isEnded = false,
                currentPosition = 0L,
                duration = null,
            )
        }
    }
}

/**
 * An implementation of [VoiceMessagePlaybackManager] which uses a [VoiceMessageMediaRepo] to fetch and cache the media files,
 * and the [MediaPlayer] of the room to play them.
 */
@SingleIn(RoomScope::class)
@ContributesBinding(RoomScope::class)
class DefaultVoiceMessagePlaybackManager(
    private val mediaPlayer: MediaPlayer,
    private val voiceRecorder: VoiceRecorder,
    private val voiceMessageMediaRepoFactory: VoiceMessageMediaRepo.Factory,
    private val analyticsService: AnalyticsService,
    private val playlistRegistry: VoiceMessagePlaylistRegistry,
    private val cueProvider: VoiceMessageCueProvider,
    voicePlayerStore: VoicePlayerStore,
    @RoomCoroutineScope
    private val roomCoroutineScope: CoroutineScope,
) : VoiceMessagePlaybackManager {
    private val states = mutableMapOf<EventId, MutableStateFlow<VoiceMessagePlaybackManager.State>>()

    /** The voice message loaded in the [mediaPlayer], if any. */
    private var loadedEventId: EventId? = null

    /** Where to find the voice message to play once the current one ends, `null` if the playback must stop. */
    private var currentPlaylist: VoiceMessagePlaylist? = null
    private var downloadNextJob: Job? = null
    private val downloads = mutableMapOf<EventId, Deferred<Result<File>>>()

    /** The voice message being prepared by [preparationJob], if any. */
    private var preparingEventId: EventId? = null
    private var preparationJob: Job? = null

    private var playbackSpeed = 1f
    private var isPlayingCue = false

    init {
        mediaPlayer.state
            .onEach(::onMediaPlayerState)
            .launchIn(roomCoroutineScope)
        voicePlayerStore.playBackSpeedIndex()
            .onEach { index ->
                playbackSpeed = VoicePlayerConfig.availablePlaybackSpeeds[index]
                // Else it will be applied at the end of the cue
                if (!isPlayingCue) mediaPlayer.setPlaybackSpeed(playbackSpeed)
            }
            .launchIn(roomCoroutineScope)
        voiceRecorder.state
            .onEach { if (it is VoiceRecorderState.Recording) stopAutoPlay() }
            .launchIn(roomCoroutineScope)
    }

    override fun stateOf(eventId: EventId): StateFlow<VoiceMessagePlaybackManager.State> = stateFlowOf(eventId).asStateFlow()

    override fun playPause(voiceMessage: VoiceMessage) {
        val state = stateFlowOf(voiceMessage.eventId).value
        when {
            state.isPlaying -> {
                // Another voice message may have been requested in the meantime, it will be played once downloaded
                if (preparingEventId == null) stopAutoPlay()
                mediaPlayer.pause()
            }
            state.isReady -> {
                cancelPreparation()
                currentPlaylist = playlistRegistry.displayedPlaylist
                play(voiceMessage.eventId)
            }
            else -> {
                cancelPreparation()
                currentPlaylist = playlistRegistry.displayedPlaylist
                preparingEventId = voiceMessage.eventId
                preparationJob = roomCoroutineScope.launch { prepareAndPlay(voiceMessage) }
            }
        }
    }

    override fun seekTo(eventId: EventId, positionMs: Long) {
        if (isInControl(eventId)) {
            mediaPlayer.seekTo(positionMs)
        } else {
            stateFlowOf(eventId).update { it.copy(currentPosition = positionMs) }
        }
    }

    private suspend fun prepareAndPlay(voiceMessage: VoiceMessage): Result<Unit> {
        preparingEventId = voiceMessage.eventId
        val state = stateFlowOf(voiceMessage.eventId)
        state.update { it.copy(preparation = AsyncData.Loading()) }
        val result = prepare(voiceMessage)
        // Another voice message may have been requested in the meantime, and the cancellation may have been caught as an error.
        currentCoroutineContext().ensureActive()
        preparingEventId = null
        return result
            .mapCatchingExceptions { play(voiceMessage.eventId) }
            .onSuccess { state.update { it.copy(preparation = AsyncData.Success(Unit)) } }
            .onFailure { error ->
                analyticsService.trackError(VoiceMessageException.PlayMessageError("Error while trying to play voice message", error))
                state.update { it.copy(preparation = AsyncData.Failure(error)) }
            }
    }

    /**
     * Downloads the voice message if necessary, and loads it in the [mediaPlayer].
     */
    private suspend fun prepare(voiceMessage: VoiceMessage): Result<Unit> {
        return getMediaFile(voiceMessage).mapCatchingExceptions { mediaFile ->
            val state = stateFlowOf(voiceMessage.eventId).value
            try {
                mediaPlayer.setMedia(
                    uri = mediaFile.toURI().toString(),
                    mediaId = voiceMessage.eventId.value,
                    // Files in the voice cache have no extension so we need to set the mime type manually.
                    mimeType = MimeTypes.Ogg,
                    startPositionMs = if (state.isEnded) 0L else state.currentPosition,
                )
            } catch (e: TimeoutCancellationException) {
                // This is a CancellationException, so it would not be handled as an error
                throw IllegalStateException("The player failed to load the voice message", e)
            }
        }
    }

    /**
     * Downloads the voice message if necessary. A pending download is reused, and is not cancelled with the caller.
     */
    private suspend fun getMediaFile(voiceMessage: VoiceMessage): Result<File> {
        return downloads.getOrPut(voiceMessage.eventId) {
            roomCoroutineScope.async(start = CoroutineStart.LAZY) {
                try {
                    voiceMessageMediaRepoFactory.create(
                        mediaSource = voiceMessage.mediaSource,
                        mimeType = voiceMessage.mimeType,
                        filename = voiceMessage.filename,
                    ).getMediaFile()
                } finally {
                    downloads.remove(voiceMessage.eventId)
                }
            }
        }.await()
    }

    private fun downloadNext(eventId: EventId) {
        downloadNextJob?.cancel()
        val playlist = currentPlaylist ?: return
        downloadNextJob = roomCoroutineScope.launch {
            playlist.nextFlow(eventId).filterNotNull().collectLatest { getMediaFile(it) }
        }
    }

    private fun playNext(eventId: EventId) {
        downloadNextJob?.cancel()
        // The user may have requested another voice message, which is being downloaded
        if (preparingEventId != null) return
        val playlist = currentPlaylist ?: return
        preparationJob = roomCoroutineScope.launch {
            // Search again after the cue: the next voice message may have been deleted, or the list may not be displayed anymore.
            val next = playlist.findNextIfDisplayed(eventId)
                ?.takeIf { playCue() }
                ?.let { playlist.findNextIfDisplayed(eventId) }
            if (next == null) {
                currentPlaylist = null
            } else {
                prepareAndPlay(next)
                    .onSuccess { playlist.onAutoPlay(next.eventId) }
                    .onFailure { currentPlaylist = null }
            }
        }
    }

    private suspend fun VoiceMessagePlaylist.findNextIfDisplayed(eventId: EventId): VoiceMessage? {
        return findNext(eventId)?.takeIf { playlistRegistry.displayedPlaylist == this }
    }

    /**
     * Plays the sound separating two voice messages, always at normal speed.
     *
     * @return `false` if it has been interrupted, for instance because the audio focus has been lost.
     */
    private suspend fun playCue(): Boolean {
        isPlayingCue = true
        mediaPlayer.setPlaybackSpeed(1f)
        try {
            mediaPlayer.setMedia(uri = cueProvider.getUri(), mediaId = CUE_MEDIA_ID, mimeType = MimeTypes.Ogg)
            mediaPlayer.play()
            return mediaPlayer.state.first { it.mediaId != CUE_MEDIA_ID || !it.isPlaying }
                .let { it.mediaId == CUE_MEDIA_ID && it.isEnded }
        } catch (e: TimeoutCancellationException) {
            Timber.w(e, "Unable to load the voice message cue")
            return true
        } finally {
            isPlayingCue = false
            mediaPlayer.setPlaybackSpeed(playbackSpeed)
        }
    }

    private fun stopAutoPlay() {
        downloadNextJob?.cancel()
        if (currentPlaylist != null && preparingEventId == null) {
            // Between two voice messages
            preparationJob?.cancel()
        }
        currentPlaylist = null
    }

    private fun cancelPreparation() {
        preparationJob?.cancel()
        preparationJob = null
        preparingEventId?.let { eventId ->
            stateFlowOf(eventId).update { it.copy(preparation = AsyncData.Uninitialized) }
        }
        preparingEventId = null
    }

    private fun play(eventId: EventId) {
        // Never start playback while a voice message is being recorded, otherwise it would be captured by the recording.
        // This can happen if the media file finishes downloading after the recording started.
        if (voiceRecorder.state.value is VoiceRecorderState.Recording) {
            Timber.d("Ignoring play request for $eventId while recording a voice message")
            return
        }
        if (isInControl(eventId)) {
            mediaPlayer.play()
            // Do not wait for the state to be collected, else the voice message would briefly be neither loading nor playing.
            onMediaPlayerState(mediaPlayer.state.value)
            if (stateFlowOf(eventId).value.isPlaying) {
                downloadNext(eventId)
            }
        }
    }

    private fun onMediaPlayerState(mediaPlayerState: MediaPlayer.State) {
        // The player is shared with the composer, so the loaded media may not be a voice message of the room.
        val eventId = states.keys.find { it.value == mediaPlayerState.mediaId }
        if (eventId != loadedEventId) {
            loadedEventId?.let { previousEventId ->
                stateFlowOf(previousEventId).update { it.copy(isReady = false, isPlaying = false) }
            }
            loadedEventId = eventId
        }
        if (eventId != null) {
            val isEnding = mediaPlayerState.isEnded && !stateFlowOf(eventId).value.isEnded
            stateFlowOf(eventId).update {
                it.copy(
                    isReady = mediaPlayerState.isReady,
                    isPlaying = mediaPlayerState.isPlaying,
                    isEnded = mediaPlayerState.isEnded,
                    currentPosition = mediaPlayerState.currentPosition,
                    duration = mediaPlayerState.duration,
                )
            }
            if (isEnding) {
                playNext(eventId)
            }
        } else if (mediaPlayerState.mediaId != null && mediaPlayerState.mediaId != CUE_MEDIA_ID) {
            stopAutoPlay()
        }
    }

    private fun isInControl(eventId: EventId): Boolean = mediaPlayer.state.value.let {
        it.mediaId == eventId.value && (it.isReady || it.isEnded)
    }

    private fun stateFlowOf(eventId: EventId) = states.getOrPut(eventId) { MutableStateFlow(VoiceMessagePlaybackManager.State.Initial) }
}

private const val CUE_MEDIA_ID = "voice_message_cue"
