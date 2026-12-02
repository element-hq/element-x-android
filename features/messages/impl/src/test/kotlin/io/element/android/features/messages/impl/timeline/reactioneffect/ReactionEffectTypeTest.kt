/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.timeline.reactioneffect

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ReactionEffectTypeTest {
    @Test
    fun `reactions are mapped to their effect`() {
        assertThat(ReactionEffectType.forReactionKey("🎉")).isEqualTo(ReactionEffectType.Confetti)
        assertThat(ReactionEffectType.forReactionKey("🔥")).isEqualTo(ReactionEffectType.Fire)
        assertThat(ReactionEffectType.forReactionKey("✨")).isEqualTo(ReactionEffectType.Sparkles)
        assertThat(ReactionEffectType.forReactionKey("🎆")).isEqualTo(ReactionEffectType.Fireworks)
        assertThat(ReactionEffectType.forReactionKey("☔")).isEqualTo(ReactionEffectType.Rainfall)
        assertThat(ReactionEffectType.forReactionKey("💚")).isEqualTo(ReactionEffectType.Hearts(listOf(ParticleColors.green)))
    }

    @Test
    fun `variation selectors are ignored`() {
        assertThat(ReactionEffectType.forReactionKey("❤️")).isEqualTo(ReactionEffectType.forReactionKey("❤"))
        assertThat(ReactionEffectType.forReactionKey("❄️")).isEqualTo(ReactionEffectType.Snowfall)
    }

    @Test
    fun `other reactions have no effect`() {
        assertThat(ReactionEffectType.forReactionKey("👍")).isNull()
        assertThat(ReactionEffectType.forReactionKey("Custom text")).isNull()
    }

    @Test
    fun `every effect has particles to emit`() {
        listOf(
            ReactionEffectType.Confetti,
            ReactionEffectType.Hearts(listOf(ParticleColors.red)),
            ReactionEffectType.Fire,
            ReactionEffectType.Sparkles,
            ReactionEffectType.Fireworks,
            ReactionEffectType.Snowfall,
            ReactionEffectType.Rainfall,
        ).forEach { type ->
            val emitters = type.emitters(isDarkTheme = false)
            assertThat(emitters).isNotEmpty()
            assertThat(emitters.all { emitter -> emitter.cells.isNotEmpty() && emitter.cells.all { it.birthRate > 0 } }).isTrue()
        }
    }
}
