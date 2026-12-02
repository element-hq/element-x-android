/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.timeline.reactioneffect

import android.content.Context
import android.os.PowerManager
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import io.element.android.libraries.androidutils.system.areAnimationsEnabled

private data class PlayingEffect(val type: ReactionEffectType, val origin: Offset, val id: Long)

/**
 * Provides [LocalReactionEffectTrigger] to [content] and plays the effects over it, regardless of where its reaction pill is.
 *
 * @param pendingEffect the effect waiting for its reaction pill to be displayed.
 * @param onConsumeEffect called once [pendingEffect] has been played, or skipped because animations are off.
 * @param modifier the modifier to apply to the host.
 * @param content the content the effects are played over, usually the timeline.
 */
@Composable
fun ReactionEffectsHost(
    pendingEffect: PendingReactionEffect?,
    onConsumeEffect: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val hapticFeedback = LocalHapticFeedback.current
    val latestOnConsumeEffect by rememberUpdatedState(onConsumeEffect)
    val hostCoordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    var playingEffect by remember { mutableStateOf<PlayingEffect?>(null) }

    val trigger = remember(pendingEffect) {
        ReactionEffectTrigger(pendingEffect) { effect, originInWindow ->
            latestOnConsumeEffect()
            val coordinates = hostCoordinates[0]?.takeIf { it.isAttached } ?: return@ReactionEffectTrigger
            if (!context.canPlayParticleEffects()) return@ReactionEffectTrigger
            playingEffect = PlayingEffect(
                type = effect.type,
                origin = coordinates.windowToLocal(originInWindow),
                id = (playingEffect?.id ?: 0) + 1,
            )
            hapticFeedback.performHapticFeedback(HapticFeedbackType.Confirm)
        }
    }

    Box(modifier.onPlaced { hostCoordinates[0] = it }) {
        CompositionLocalProvider(LocalReactionEffectTrigger provides trigger) {
            content()
        }
        playingEffect?.let { effect ->
            // A new effect replaces the one still playing.
            key(effect.id) {
                ParticleEffectView(
                    type = effect.type,
                    origin = effect.origin,
                    onFinish = { playingEffect = null },
                    modifier = Modifier.matchParentSize(),
                )
            }
        }
    }
}

// Like on iOS, they are skipped when the user wants less motion or to save battery.
private fun Context.canPlayParticleEffects(): Boolean {
    val isPowerSaveMode = (getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isPowerSaveMode == true
    return areAnimationsEnabled() && !isPowerSaveMode
}
