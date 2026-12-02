/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.timeline.reactioneffect

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import io.element.android.compound.theme.ElementTheme
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * Plays the particle effect of [type] fired from [origin], in this view's coordinates, then calls [onFinish].
 * It doesn't handle touches, so it can be drawn over interactive content.
 */
@Composable
internal fun ParticleEffectView(
    type: ReactionEffectType,
    origin: Offset,
    onFinish: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current.density
    val isDarkTheme = !ElementTheme.isLightTheme
    val system = remember { ParticleSystem(type.emitters(isDarkTheme), density, origin) }
    val latestOnFinish by rememberUpdatedState(onFinish)
    // Only read while drawing, so that a new frame redraws the canvas without recomposing.
    var frameTime by remember { mutableLongStateOf(0L) }
    LaunchedEffect(system) {
        var previous = withFrameNanos { it }
        do {
            val now = withFrameNanos { it }
            // Caps the step so that a dropped frame doesn't make the particles jump.
            val isRunning = system.update(((now - previous) / 1_000_000_000f).coerceAtMost(0.05f))
            previous = now
            frameTime = now
        } while (isRunning)
        latestOnFinish()
    }
    Canvas(modifier.onSizeChanged { system.viewSize = it }) {
        frameTime
        system.draw(this)
    }
}

private class Particle(
    val cell: ParticleCell,
    val isAdditive: Boolean,
    var x: Float,
    var y: Float,
    var vx: Float,
    var vy: Float,
    val lifetime: Float,
    var alpha: Float,
    var scale: Float,
    val spin: Float,
) {
    var age = 0f
    var rotation = 0f
    var red = cell.color.red
    var green = cell.color.green
    var blue = cell.color.blue
}

private class ParticleSystem(
    private val emitters: List<ParticleEmitter>,
    private val pxPerDp: Float,
    private val origin: Offset,
) {
    var viewSize = IntSize.Zero
    private val particles = ArrayList<Particle>()

    // Fractional particles carried over to the next frame, per emitter and cell.
    private val pendingBirths = emitters.map { FloatArray(it.cells.size) }
    private var elapsed = 0f
    private val heartPath = heartPath()
    private val sparklePath = sparklePath()

    /** Moves the effect forward by [dt] seconds, returns false once it's over. */
    fun update(dt: Float): Boolean {
        elapsed += dt
        val iterator = particles.iterator()
        while (iterator.hasNext()) {
            val particle = iterator.next()
            particle.advance(dt)
            if (particle.isDead()) iterator.remove()
        }
        if (viewSize != IntSize.Zero) {
            emitters.forEachIndexed { emitterIndex, emitter -> emit(emitter, pendingBirths[emitterIndex], dt) }
        }
        return particles.isNotEmpty() || emitters.any { elapsed < it.delay + it.burstDuration }
    }

    private fun emit(emitter: ParticleEmitter, pending: FloatArray, dt: Float) {
        val emitterTime = elapsed - emitter.delay
        if (emitterTime < 0 || emitterTime > emitter.burstDuration) return
        emitter.cells.forEachIndexed { cellIndex, cell ->
            if (cell.duration != null && emitterTime > cell.duration) return@forEachIndexed
            pending[cellIndex] += cell.birthRate * dt
            while (pending[cellIndex] >= 1f) {
                pending[cellIndex] -= 1f
                particles += spawn(emitter, cell)
            }
        }
    }

    private fun spawn(emitter: ParticleEmitter, cell: ParticleCell): Particle {
        val (x, y) = when (val position = emitter.position) {
            is EmitterPosition.Origin -> Offset(
                x = origin.x + spread(position.width / 2) * pxPerDp,
                y = origin.y + spread(position.height / 2) * pxPerDp,
            )
            EmitterPosition.TopEdge -> Offset(Random.nextFloat() * viewSize.width, -20 * pxPerDp)
            is EmitterPosition.Fraction -> Offset(viewSize.width * position.x, viewSize.height * position.y)
        }
        val angle = cell.emissionAngle + spread(cell.emissionRange / 2)
        val velocity = (cell.velocity + spread(cell.velocityRange)) * pxPerDp
        return Particle(
            cell = cell,
            isAdditive = emitter.isAdditive,
            x = x,
            y = y,
            vx = cos(angle) * velocity,
            vy = sin(angle) * velocity,
            lifetime = cell.lifetime + spread(cell.lifetimeRange),
            alpha = (cell.color.alpha + spread(cell.alphaRange)).coerceIn(0f, 1f),
            scale = cell.scale + spread(cell.scaleRange),
            spin = cell.spin + spread(cell.spinRange),
        )
    }

    private fun Particle.advance(dt: Float) {
        age += dt
        vy += cell.yAcceleration * pxPerDp * dt
        x += vx * dt
        y += vy * dt
        rotation += spin * dt
        alpha += cell.alphaSpeed * dt
        scale += cell.scaleSpeed * dt
        red = (red + cell.redSpeed * dt).coerceIn(0f, 1f)
        green = (green + cell.greenSpeed * dt).coerceIn(0f, 1f)
        blue = (blue + cell.blueSpeed * dt).coerceIn(0f, 1f)
    }

    private fun Particle.isDead(): Boolean {
        // Particles falling off the bottom of the view are never coming back.
        val isBelowView = viewSize != IntSize.Zero && vy > 0 && y > viewSize.height + 50 * pxPerDp
        return age >= lifetime || alpha <= 0f || scale <= 0f || isBelowView
    }

    fun draw(scope: DrawScope) = with(scope) {
        particles.forEach { particle ->
            val color = Color(particle.red, particle.green, particle.blue, particle.alpha.coerceIn(0f, 1f))
            val blendMode = if (particle.isAdditive) BlendMode.Plus else DrawScope.DefaultBlendMode
            withTransform({
                translate(particle.x, particle.y)
                rotate(Math.toDegrees(particle.rotation.toDouble()).toFloat(), pivot = Offset.Zero)
                scale(particle.scale * pxPerDp, particle.scale * pxPerDp, pivot = Offset.Zero)
            }) {
                drawShape(particle.cell.shape, color, blendMode)
            }
        }
    }

    // Draws the shape centred on 0,0 and sized in dp, the transform scales it to pixels.
    private fun DrawScope.drawShape(shape: ParticleShape, color: Color, blendMode: BlendMode) {
        when (shape) {
            is ParticleShape.RoundedRect -> drawRoundRect(
                color = color,
                topLeft = Offset(-shape.width / 2, -shape.height / 2),
                size = Size(shape.width, shape.height),
                cornerRadius = CornerRadius(shape.cornerRadius),
                blendMode = blendMode,
            )
            is ParticleShape.Circle -> drawCircle(color = color, radius = shape.radius, center = Offset.Zero, blendMode = blendMode)
            is ParticleShape.SoftCircle -> drawCircle(
                brush = Brush.radialGradient(listOf(color, color.copy(alpha = 0f)), center = Offset.Zero, radius = shape.radius),
                radius = shape.radius,
                center = Offset.Zero,
                blendMode = blendMode,
            )
            is ParticleShape.Heart -> withTransform({ scale(shape.size, shape.size, pivot = Offset.Zero) }) {
                drawPath(heartPath, color = color, blendMode = blendMode)
            }
            is ParticleShape.Sparkle -> withTransform({ scale(shape.size, shape.size, pivot = Offset.Zero) }) {
                drawPath(sparklePath, color = color, blendMode = blendMode)
            }
        }
    }
}

private fun spread(range: Float): Float = if (range == 0f) 0f else (Random.nextFloat() * 2 - 1) * range

/** A heart fitting in a 1x1 square centred on 0,0. */
private fun heartPath() = Path().apply {
    moveTo(0f, 0.45f)
    cubicTo(-0.4f, 0.15f, -0.55f, -0.15f, -0.35f, -0.35f)
    cubicTo(-0.2f, -0.5f, -0.05f, -0.45f, 0f, -0.28f)
    cubicTo(0.05f, -0.45f, 0.2f, -0.5f, 0.35f, -0.35f)
    cubicTo(0.55f, -0.15f, 0.4f, 0.15f, 0f, 0.45f)
    close()
}

/** A four pointed star fitting in a 1x1 square centred on 0,0. */
private fun sparklePath() = Path().apply {
    moveTo(0f, -0.5f)
    quadraticTo(0f, 0f, 0.5f, 0f)
    quadraticTo(0f, 0f, 0f, 0.5f)
    quadraticTo(0f, 0f, -0.5f, 0f)
    quadraticTo(0f, 0f, 0f, -0.5f)
    close()
}
