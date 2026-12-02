/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.timeline.reactioneffect

import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import io.element.android.libraries.matrix.api.timeline.item.event.EventOrTransactionId

/**
 * Lets the pill of a [PendingReactionEffect]'s reaction play it once displayed, see [reactionEffectOrigin].
 */
@Stable
class ReactionEffectTrigger internal constructor(
    val pendingEffect: PendingReactionEffect?,
    private val onPlay: (PendingReactionEffect, originInWindow: Offset) -> Unit,
) {
    private var hasPlayed = false

    /** The key of the reaction whose pill should play the pending effect on the given event, if any. */
    fun pendingReactionKey(eventOrTransactionId: EventOrTransactionId?): String? {
        return pendingEffect?.takeIf { !hasPlayed && it.eventOrTransactionId == eventOrTransactionId }?.key
    }

    internal fun play(originInWindow: Offset) {
        val effect = pendingEffect ?: return
        if (hasPlayed) return
        hasPlayed = true
        onPlay(effect, originInWindow)
    }
}

val LocalReactionEffectTrigger = compositionLocalOf<ReactionEffectTrigger?> { null }

/**
 * Plays the pending effect from the centre of this reaction pill as soon as it's laid out on screen.
 */
fun Modifier.reactionEffectOrigin(trigger: ReactionEffectTrigger): Modifier = onGloballyPositioned { coordinates ->
    // Empty when the pill is scrolled out of the visible part of the timeline.
    val bounds = coordinates.boundsInWindow()
    if (!bounds.isEmpty) {
        trigger.play(bounds.center)
    }
}
