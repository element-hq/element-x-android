/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.markup

import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.IntSize
import kotlin.math.max

/** What a stroke paints with: a flat color, or the image underneath it, blurred. */
sealed interface MarkupTool {
    data class Pen(val color: Color) : MarkupTool
    data object Blur : MarkupTool
}

/**
 * A freehand stroke, normalized to the image's longest side so one stroke can be drawn on a
 * screen-sized decode and exported at source resolution. Its path cache is a private memo, outside
 * the data class contract: equals, hashCode, copy and toString never see it.
 */
@Suppress("DataClassShouldBeImmutable")
@Immutable
data class MarkupStroke(
    val points: List<Offset>,
    val tool: MarkupTool,
    val width: Float,
) {
    // One holder, so a reader can't pair a path with the other thread's scale.
    @Volatile
    private var cache: PathCache? = null

    /** Smoothed path in image pixels. Memoised per scale so a redraw doesn't rebuild it. */
    internal fun pathAt(longestSide: Float): Path {
        cache?.takeIf { it.scale == longestSide }?.let { return it.path }
        return points.toSmoothedPath(longestSide).also { cache = PathCache(longestSide, it) }
    }

    private data class PathCache(val scale: Float, val path: Path)
}

/** False for a stroke drawn wholly in the letterbox, which no one could see or export. */
internal fun MarkupStroke.touches(imageSize: IntSize): Boolean {
    val longestSide = max(imageSize.width, imageSize.height).toFloat()
    if (longestSide <= 0f) return false
    val maxX = imageSize.width / longestSide
    val maxY = imageSize.height / longestSide
    return points.any { point ->
        point.x >= 0f && point.y >= 0f && point.x <= maxX && point.y <= maxY
    }
}

/** Normalized points back into image pixels. Kept separate so the scaling is testable on the JVM. */
internal fun List<Offset>.scaledBy(longestSide: Float): List<Offset> = map { it * longestSide }

/** Midpoint quadratic Bézier, which rounds off the corners a lineTo() chain would leave. */
internal fun List<Offset>.toSmoothedPath(longestSide: Float): Path {
    val points = scaledBy(longestSide)
    val path = Path()
    val first = points.firstOrNull() ?: return path
    path.moveTo(first.x, first.y)
    if (points.size == 1) {
        // Zero-length segment so a tap paints a round-capped dot. Only a tap: on a real stroke
        // this spur runs across the line and the stroker renders the cusp as a detached blob.
        path.lineTo(first.x + DOT_EPSILON, first.y)
        return path
    }
    for (index in 1 until points.size) {
        val previous = points[index - 1]
        val point = points[index]
        path.quadraticTo(
            x1 = previous.x,
            y1 = previous.y,
            x2 = (previous.x + point.x) / 2f,
            y2 = (previous.y + point.y) / 2f,
        )
    }
    return path
}

private const val DOT_EPSILON = 0.01f
