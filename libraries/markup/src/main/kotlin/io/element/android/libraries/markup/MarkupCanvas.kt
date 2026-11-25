/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.markup

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.toSize
import kotlin.math.max

/** Image and strokes draw inside one transform, so they share a coordinate space by construction. */
@Composable
fun MarkupCanvas(
    image: ImageBitmap,
    state: MarkupState,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val imageSize = remember(image) { IntSize(image.width, image.height) }
    val longestSide = remember(imageSize) { max(imageSize.width, imageSize.height).toFloat() }
    var canvasSize by remember { mutableStateOf(Size.Zero) }
    val transform = remember(canvasSize, imageSize) { ImageTransform.fit(canvasSize, imageSize) }
    // Captured in image pixels, stored as a fraction of the longest side.
    val brushWidth = remember(state.brushWidth, transform, longestSide, density) {
        transform.canvasToImageLength(with(density) { state.brushWidth.toPx() }) / longestSide
    }
    val effects = remember(image) { MarkupEffects(image) }
    val liveStroke = remember { LiveStroke() }

    Canvas(
        modifier = modifier
            .onSizeChanged { canvasSize = it.toSize() }
            .pointerInput(transform, state.tool, brushWidth) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    state.isDrawing = true
                    try {
                        liveStroke.start(transform.canvasToImage(down.position) / longestSide)
                        drag(down.id) { change ->
                            // Sub-frame samples; dropping these turns fast strokes into polygons.
                            change.historical.forEach {
                                liveStroke.add(transform.canvasToImage(it.position) / longestSide)
                            }
                            liveStroke.add(transform.canvasToImage(change.position) / longestSide)
                            change.consume()
                        }
                        liveStroke.finish(state.tool, brushWidth)
                            ?.takeIf { it.touches(imageSize) }
                            ?.let(state::commit)
                    } finally {
                        // A cancelled gesture must not leave the chrome hidden.
                        state.isDrawing = false
                    }
                }
            }
    ) {
        withTransform({
            translate(transform.offset.x, transform.offset.y)
            scale(transform.scale, transform.scale, pivot = Offset.Zero)
        }) {
            drawImage(image)
            // Letterbox ink would be dropped by the export bitmap, so stop at the edge.
            clipRect(
                left = 0f,
                top = 0f,
                right = imageSize.width.toFloat(),
                bottom = imageSize.height.toFloat(),
            ) {
                state.strokes.forEach {
                    drawStroke(it.pathAt(longestSide), effects.brushFor(it.tool), it.width * longestSide)
                }
                liveStroke.draw(this, effects.brushFor(state.tool), brushWidth * longestSide, longestSide)
            }
        }
    }
}

private fun DrawScope.drawStroke(
    path: Path,
    brush: Brush,
    width: Float,
) {
    drawPath(
        path = path,
        brush = brush,
        style = Stroke(width = width, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
}

/** Its points are snapshot state, so a new sample repaints without recomposing. */
@Stable
private class LiveStroke {
    private val points = mutableStateListOf<Offset>()

    fun start(point: Offset) {
        points.clear()
        points += point
    }

    /** Samples closer than roughly an image pixel add nothing but memory. */
    fun add(point: Offset) {
        val previous = points.lastOrNull() ?: return
        if ((point - previous).getDistanceSquared() < MIN_SAMPLE_DISTANCE_SQ) return
        points += point
    }

    fun draw(scope: DrawScope, brush: Brush, width: Float, longestSide: Float) {
        if (points.isEmpty()) return
        scope.drawStroke(points.toSmoothedPath(longestSide), brush, width)
    }

    fun finish(tool: MarkupTool, width: Float): MarkupStroke? {
        val stroke = points
            .takeIf { it.isNotEmpty() }
            ?.let { MarkupStroke(points = it.toList(), tool = tool, width = width) }
        points.clear()
        return stroke
    }
}

// (1 / 4000)² — about a pixel on a 4000px photo, in normalized units.
private const val MIN_SAMPLE_DISTANCE_SQ = 0.00000006f
