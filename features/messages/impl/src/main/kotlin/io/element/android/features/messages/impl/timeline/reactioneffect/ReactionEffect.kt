/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.timeline.reactioneffect

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import io.element.android.libraries.matrix.api.timeline.item.event.EventOrTransactionId

/**
 * A particle effect played when the user adds a reaction to an event, from the reaction's pill.
 */
@Immutable
sealed interface ReactionEffectType {
    data object Confetti : ReactionEffectType
    data class Hearts(val colors: List<Color>) : ReactionEffectType
    data object Fire : ReactionEffectType
    data object Sparkles : ReactionEffectType
    data object Fireworks : ReactionEffectType
    data object Snowfall : ReactionEffectType
    data object Rainfall : ReactionEffectType

    companion object {
        /**
         * Clients disagree on emoji variation selectors (`❤` vs `❤️`), so they're ignored when matching.
         */
        fun forReactionKey(key: String): ReactionEffectType? = effects[key.replace(VARIATION_SELECTOR, "")]

        private const val VARIATION_SELECTOR = "️"

        private val redAndPink = Hearts(listOf(ParticleColors.red, ParticleColors.pink))
        private val pink = Hearts(listOf(ParticleColors.pink))

        // Keys without variation selectors, see `forReactionKey`. Kept in sync with Element X iOS.
        private val effects: Map<String, ReactionEffectType> = buildMap {
            listOf("🎉", "🎊", "🥳").forEach { put(it, Confetti) }
            listOf("❤", "❣", "♥").forEach { put(it, redAndPink) }
            listOf("🩷", "💖", "💗", "💓", "💞", "💕", "💘", "💝").forEach { put(it, pink) }
            put("🧡", Hearts(listOf(ParticleColors.orange)))
            put("💛", Hearts(listOf(ParticleColors.yellow)))
            put("💚", Hearts(listOf(ParticleColors.green)))
            put("💙", Hearts(listOf(ParticleColors.blue)))
            put("🩵", Hearts(listOf(ParticleColors.cyan)))
            put("💜", Hearts(listOf(ParticleColors.purple)))
            put("🤎", Hearts(listOf(ParticleColors.brown)))
            put("🩶", Hearts(listOf(ParticleColors.gray)))
            // Paired with a contrasting shade so that they still show on a background of the same colour.
            put("🖤", Hearts(listOf(Color.Black, Color.DarkGray)))
            put("🤍", Hearts(listOf(Color.White, Color.LightGray)))
            put("❄", Snowfall)
            listOf("🌧", "⛈", "🌦", "☔").forEach { put(it, Rainfall) }
            put("🔥", Fire)
            listOf("✨", "❇", "🌟").forEach { put(it, Sparkles) }
            listOf("🎆", "🎇", "🧨").forEach { put(it, Fireworks) }
        }
    }
}

/**
 * An effect waiting for the pill of the reaction [key] on the event [eventOrTransactionId] to be displayed, so it can be played from there.
 */
@Immutable
data class PendingReactionEffect(
    val eventOrTransactionId: EventOrTransactionId,
    val key: String,
    val type: ReactionEffectType,
)

/**
 * Decorative colours for the particles, they don't need to follow the theme.
 */
internal object ParticleColors {
    val red = Color(0xFFFF3B30)
    val orange = Color(0xFFFF9500)
    val yellow = Color(0xFFFFCC00)
    val green = Color(0xFF34C759)
    val blue = Color(0xFF007AFF)
    val pink = Color(0xFFFF2D55)
    val cyan = Color(0xFF32ADE6)
    val purple = Color(0xFFAF52DE)
    val brown = Color(0xFFA2845E)
    val gray = Color(0xFF8E8E93)

    val confetti = listOf(red, orange, yellow, green, blue, pink)
}
