/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.voiceplayer.impl

import io.element.android.libraries.matrix.api.core.EventId
import io.element.android.libraries.matrix.api.media.MediaSource

/**
 * What is needed to play a voice message.
 *
 * NB: Different voice messages can use the same content uri (e.g. in case of a forward of a voice message),
 * so only [eventId] uniquely identifies a voice message.
 *
 * @property eventId the event carrying the voice message.
 * @property mediaSource where the audio is fetched from.
 * @property mimeType the MIME type of the audio, or `null` when the event did not state it.
 * @property filename the file name, or `null` when the event did not state it.
 */
data class VoiceMessage(
    val eventId: EventId,
    val mediaSource: MediaSource,
    val mimeType: String?,
    val filename: String?,
)
