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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.toSize
import kotlinx.collections.immutable.ImmutableList
import me.saket.telephoto.zoomable.EnabledZoomGestures
import me.saket.telephoto.zoomable.ZoomSpec
import me.saket.telephoto.zoomable.ZoomableContentLocation
import me.saket.telephoto.zoomable.rememberZoomableState
import me.saket.telephoto.zoomable.zoomable
import kotlin.math.max

/** Image and strokes draw inside one transform, so they share a coordinate space by construction. */
@Composable
fun MarkupCanvas(
    image: ImageBitmap,
    state: MarkupState,
    contentDescription: String?,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val zoomableState = rememberZoomableState(ZoomSpec(maxZoomFactor = MAX_ZOOM))
    LaunchedEffect(Unit) {
        zoomableState.setContentLocation(ZoomableContentLocation.SameAsLayoutBounds)
    }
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
            .imageSemantics(contentDescription)
            // ZoomOnly leaves one-finger drags alone, which is what frees them for drawing. The
            // transform applies to the whole canvas, so strokes ride along with the image and
            // ImageTransform.fit below keeps working in the untransformed space.
            .zoomable(
                state = zoomableState,
                gestures = EnabledZoomGestures.ZoomOnly,
                onDoubleClick = null,
            )
            .onSizeChanged { canvasSize = it.toSize() }
            .strokeInput(state, liveStroke, transform, imageSize, brushWidth)
    ) {
        // Fit to the size being drawn at, not to onSizeChanged state: that round-trip costs a
        // frame, and the frame before it has no transform to draw with.
        drawMarkupScene(
            image = image,
            transform = ImageTransform.fit(size, imageSize),
            imageSize = imageSize,
            longestSide = longestSide,
            strokes = state.strokes,
            effects = effects,
        ) {
            liveStroke.draw(this, effects.brushFor(state.tool), brushWidth * longestSide, longestSide)
        }
    }
}

/** Read-only counterpart of [MarkupCanvas]: the same scene, without the gesture handling. */
@Composable
fun MarkupImage(
    image: ImageBitmap,
    strokes: ImmutableList<MarkupStroke>,
    contentDescription: String?,
    modifier: Modifier = Modifier,
) {
    val imageSize = remember(image) { IntSize(image.width, image.height) }
    val longestSide = remember(imageSize) { max(imageSize.width, imageSize.height).toFloat() }
    val effects = remember(image) { MarkupEffects(image) }

    Canvas(modifier = modifier.imageSemantics(contentDescription)) {
        drawMarkupScene(
            image = image,
            transform = ImageTransform.fit(size, imageSize),
            imageSize = imageSize,
            longestSide = longestSide,
            strokes = strokes,
            effects = effects,
        )
    }
}

private fun Modifier.imageSemantics(contentDescription: String?): Modifier =
    if (contentDescription == null) {
        this
    } else {
        semantics {
            this.contentDescription = contentDescription
            role = Role.Image
        }
    }

/** One place where image and strokes meet, so a preview can't drift from the canvas or the export. */
private fun DrawScope.drawMarkupScene(
    image: ImageBitmap,
    transform: ImageTransform,
    imageSize: IntSize,
    longestSide: Float,
    strokes: List<MarkupStroke>,
    effects: MarkupEffects,
    drawInProgress: (DrawScope.() -> Unit)? = null,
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
            strokes.forEach {
                drawStroke(it.pathAt(longestSide), effects.brushFor(it.tool), it.width * longestSide)
            }
            drawInProgress?.invoke(this)
        }
    }
}

/**
 * One finger draws. A second means a pinch, so the stroke is dropped and the zoomable above this
 * modifier takes over — which is why nothing here is ever consumed: the main pass runs inner to
 * outer, so consuming would starve the pinch of the events it needs.
 */
private fun Modifier.strokeInput(
    state: MarkupState,
    liveStroke: LiveStroke,
    transform: ImageTransform,
    imageSize: IntSize,
    brushWidth: Float,
) = pointerInput(transform, state.tool, brushWidth) {
    val longestSide = max(imageSize.width, imageSize.height).toFloat()
    fun normalized(point: Offset) = transform.canvasToImage(point) / longestSide

    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        state.isDrawing = true
        try {
            liveStroke.start(normalized(down.position))
            while (true) {
                val event = awaitPointerEvent()
                // Cancel the drawing if we detect multiTouch (zooming)
                if (event.changes.count { it.pressed } > 1) {
                    liveStroke.cancel()
                    return@awaitEachGesture
                }
                val change = event.changes.first()
                // Sub-frame samples
                change.historical.forEach { liveStroke.add(normalized(it.position)) }
                liveStroke.add(normalized(change.position))
                if (!change.pressed) break
            }
            liveStroke.finish(state.tool, brushWidth)
                ?.takeIf { it.touches(imageSize) }
                ?.let(state::commit)
        } finally {
            state.isDrawing = false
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

    fun cancel() = points.clear()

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

/** Drawing detail wants to go further in than the preview's 4x. */
private const val MAX_ZOOM = 6f

private const val MIN_SAMPLE_DISTANCE_SQ = 0.00000006f
