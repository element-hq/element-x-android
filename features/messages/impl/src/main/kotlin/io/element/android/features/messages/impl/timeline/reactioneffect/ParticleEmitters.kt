/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.timeline.reactioneffect

import androidx.compose.ui.graphics.Color
import kotlin.math.PI

private const val UP = (-PI / 2).toFloat()
private const val DOWN = (PI / 2).toFloat()
private const val ALL_AROUND = (2 * PI).toFloat()

internal sealed interface ParticleShape {
    data class RoundedRect(val width: Float, val height: Float, val cornerRadius: Float) : ParticleShape
    data class Circle(val radius: Float) : ParticleShape

    /** A circle fading out towards its edge. */
    data class SoftCircle(val radius: Float) : ParticleShape
    data class Heart(val size: Float) : ParticleShape
    data class Sparkle(val size: Float) : ParticleShape
}

/**
 * A kind of particle and how it moves, modelled after Core Animation's `CAEmitterCell` so the effects match Element X iOS.
 * Distances are in dp and times in seconds. Every `xxxRange` randomises `xxx` by ± that amount.
 */
internal data class ParticleCell(
    val shape: ParticleShape,
    val color: Color,
    // Particles per second.
    val birthRate: Float,
    // Only emits for this long when set, even if the emitter keeps going.
    val duration: Float? = null,
    val lifetime: Float,
    val lifetimeRange: Float = 0f,
    val velocity: Float = 0f,
    val velocityRange: Float = 0f,
    // Radians, 0 pointing right and [UP] pointing up.
    val emissionAngle: Float = UP,
    // The width of the cone the particles are fired in, around [emissionAngle].
    val emissionRange: Float = 0f,
    val yAcceleration: Float = 0f,
    val alphaRange: Float = 0f,
    val alphaSpeed: Float = 0f,
    val redSpeed: Float = 0f,
    val greenSpeed: Float = 0f,
    val blueSpeed: Float = 0f,
    val scale: Float = 1f,
    val scaleRange: Float = 0f,
    val scaleSpeed: Float = 0f,
    val spin: Float = 0f,
    val spinRange: Float = 0f,
)

internal sealed interface EmitterPosition {
    /** Around the point the effect is played from, i.e. the reaction pill. */
    data class Origin(val width: Float = 0f, val height: Float = 0f) : EmitterPosition

    /** A line along the top edge of the view, slightly above it. */
    data object TopEdge : EmitterPosition

    /** A point at the given fraction of the view's size. */
    data class Fraction(val x: Float, val y: Float) : EmitterPosition
}

internal data class ParticleEmitter(
    val cells: List<ParticleCell>,
    val position: EmitterPosition,
    // How long the particles are emitted for, they keep animating until their lifetime runs out.
    val burstDuration: Float,
    val delay: Float = 0f,
    // Overlapping particles add up their colours, so that they glow.
    val isAdditive: Boolean = false,
)

internal fun ReactionEffectType.emitters(isDarkTheme: Boolean): List<ParticleEmitter> = when (this) {
    ReactionEffectType.Confetti -> listOf(
        ParticleEmitter(
            // Fired up from a single spot, like a cannon. The narrow cone keeps the burst together and gravity brings it back down.
            cells = ParticleColors.confetti.mapIndexed { index, color ->
                ParticleCell(
                    shape = if (index % 2 == 0) ParticleShape.RoundedRect(20f, 13f, 2f) else ParticleShape.Circle(5f),
                    color = color.copy(alpha = 0.75f),
                    birthRate = 240f,
                    lifetime = 4f,
                    velocity = 800f,
                    velocityRange = 250f,
                    emissionRange = (PI / 8).toFloat(),
                    yAcceleration = 900f,
                    alphaRange = 0.25f,
                    scale = 0.375f,
                    scaleRange = 0.25f,
                    spin = 4f,
                    spinRange = 8f,
                )
            },
            position = EmitterPosition.Origin(width = 24f, height = 12f),
            burstDuration = 0.25f,
        )
    )
    is ReactionEffectType.Hearts -> listOf(
        ParticleEmitter(
            // Floating gently up while they grow and fade away, drifting a little to either side.
            cells = colors.map { color ->
                ParticleCell(
                    shape = ParticleShape.Heart(18f),
                    color = color.copy(alpha = 0.85f),
                    // The same amount of hearts however many colours they come in.
                    birthRate = 24f / colors.size,
                    lifetime = 3.5f,
                    lifetimeRange = 0.5f,
                    velocity = 100f,
                    velocityRange = 30f,
                    emissionRange = (PI / 10).toFloat(),
                    yAcceleration = 10f,
                    alphaSpeed = -0.25f,
                    scale = 0.5f,
                    scaleRange = 0.2f,
                    scaleSpeed = 0.1f,
                    // A slight tilt instead of spinning.
                    spinRange = 0.5f,
                )
            },
            position = EmitterPosition.Origin(width = 24f, height = 12f),
            burstDuration = 1f,
        )
    )
    ReactionEffectType.Fire -> listOf(
        ParticleEmitter(
            cells = listOf(
                // Soft flames that burn from yellow to red as they rise and taper off.
                ParticleCell(
                    shape = ParticleShape.SoftCircle(16f),
                    color = Color(red = 1f, green = 0.85f, blue = 0.3f, alpha = 0.7f),
                    birthRate = 300f,
                    lifetime = 0.9f,
                    lifetimeRange = 0.3f,
                    velocity = 100f,
                    velocityRange = 40f,
                    emissionRange = (PI / 10).toFloat(),
                    yAcceleration = -200f,
                    alphaSpeed = -0.8f,
                    greenSpeed = -1f,
                    blueSpeed = -0.4f,
                    scaleRange = 0.3f,
                    scaleSpeed = -0.8f,
                ),
                // Embers flying out of them.
                ParticleCell(
                    shape = ParticleShape.Circle(2f),
                    color = ParticleColors.orange,
                    birthRate = 20f,
                    lifetime = 1.6f,
                    lifetimeRange = 0.5f,
                    velocity = 180f,
                    velocityRange = 80f,
                    emissionRange = (PI / 4).toFloat(),
                    yAcceleration = -60f,
                    alphaSpeed = -0.6f,
                ),
                // Smoke drifting above them, slower so that it lingers, spreading out as it grows.
                ParticleCell(
                    shape = ParticleShape.SoftCircle(24f),
                    color = ParticleColors.gray.copy(alpha = 0.3f),
                    birthRate = 30f,
                    lifetime = 2.5f,
                    lifetimeRange = 0.5f,
                    velocity = 70f,
                    velocityRange = 20f,
                    emissionRange = (PI / 6).toFloat(),
                    yAcceleration = -30f,
                    alphaSpeed = -0.12f,
                    scale = 0.5f,
                    scaleSpeed = 0.4f,
                    spinRange = 1f,
                ),
            ),
            // A short line gives the flames a base instead of a single point.
            position = EmitterPosition.Origin(width = 60f),
            burstDuration = 1f,
            // Overlapping flames glow in the dark, additive blending would wash them out to white in light mode.
            isAdditive = isDarkTheme,
        )
    )
    ReactionEffectType.Sparkles -> listOf(
        ParticleEmitter(
            // Twinkles bursting out in every direction, shrinking as they fade.
            cells = listOf(ParticleColors.yellow, ParticleColors.orange).map { color ->
                ParticleCell(
                    shape = ParticleShape.Sparkle(16f),
                    color = color,
                    birthRate = 150f,
                    lifetime = 1.2f,
                    velocity = 250f,
                    velocityRange = 100f,
                    emissionRange = ALL_AROUND,
                    alphaSpeed = -0.8f,
                    scale = 0.6f,
                    scaleRange = 0.3f,
                    scaleSpeed = -0.4f,
                    spin = 2f,
                    spinRange = 4f,
                )
            },
            position = EmitterPosition.Origin(),
            burstDuration = 0.25f,
        )
    )
    // Rings of sparks going off in turn across the top of the view.
    ReactionEffectType.Fireworks -> ParticleColors.confetti.chunked(2).mapIndexed { index, colors ->
        val (x, y) = listOf(0.3f to 0.25f, 0.7f to 0.2f, 0.5f to 0.35f)[index % 3]
        ParticleEmitter(
            cells = colors.map { color ->
                ParticleCell(
                    shape = ParticleShape.Circle(3f),
                    color = color,
                    // Emits everything at once, roughly a hundred sparks.
                    birthRate = 2000f,
                    duration = 0.05f,
                    lifetime = 1.8f,
                    // A narrow velocity range keeps the sparks together as a ring.
                    velocity = 220f,
                    velocityRange = 40f,
                    emissionRange = ALL_AROUND,
                    yAcceleration = 120f,
                    alphaSpeed = -0.55f,
                    scale = 0.8f,
                )
            },
            position = EmitterPosition.Fraction(x, y),
            burstDuration = 0.05f,
            delay = index * 0.4f,
        )
    }
    ReactionEffectType.Snowfall -> listOf(
        ParticleEmitter(
            // Split between a near and a far layer, the far one smaller, dimmer and slower, which gives the snow some depth.
            cells = listOf(
                Triple(0.5f, 0.6f, 300f) to 60f,
                Triple(0.25f, 0.4f, 200f) to 120f,
            ).map { (params, birthRate) ->
                val (scale, alpha, velocity) = params
                ParticleCell(
                    shape = ParticleShape.Circle(6f),
                    color = ParticleColors.blue.copy(alpha = alpha),
                    birthRate = birthRate,
                    lifetime = 30f,
                    velocity = velocity,
                    velocityRange = velocity / 2,
                    emissionAngle = DOWN,
                    emissionRange = (PI / 8).toFloat(),
                    yAcceleration = 5f,
                    alphaRange = 0.2f,
                    // Fades out instead of disappearing all at once.
                    alphaSpeed = -alpha / 3,
                    scale = scale,
                    scaleRange = scale / 2,
                )
            },
            position = EmitterPosition.TopEdge,
            burstDuration = 1f,
        )
    )
    ReactionEffectType.Rainfall -> listOf(
        ParticleEmitter(
            // Thin streaks falling fast and almost straight down.
            cells = listOf(0.5f to 900f, 0.3f to 700f).map { (alpha, velocity) ->
                ParticleCell(
                    shape = ParticleShape.RoundedRect(2f, 16f, 1f),
                    color = ParticleColors.blue.copy(alpha = alpha),
                    birthRate = 80f,
                    lifetime = 2f,
                    velocity = velocity,
                    velocityRange = velocity / 4,
                    emissionAngle = DOWN,
                    emissionRange = (PI / 64).toFloat(),
                    yAcceleration = 200f,
                )
            },
            position = EmitterPosition.TopEdge,
            burstDuration = 1f,
        )
    )
}
