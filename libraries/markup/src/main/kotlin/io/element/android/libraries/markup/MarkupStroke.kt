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

/** What a stroke paints with: a flat color, or the image underneath it, blurred. */
sealed interface MarkupTool {
    data class Pen(val color: Color) : MarkupTool
    data object Blur : MarkupTool
}

/** A freehand stroke, in source-image pixel coordinates so it exports at full resolution. */
@Immutable
data class MarkupStroke(
    val points: List<Offset>,
    val tool: MarkupTool,
    val width: Float,
) {
    internal val path: Path by lazy { points.toSmoothedPath() }
}

/** False for a stroke drawn wholly in the letterbox, which no one could see or export. */
internal fun MarkupStroke.touches(imageSize: IntSize): Boolean = points.any { point ->
    point.x >= 0f && point.y >= 0f && point.x <= imageSize.width && point.y <= imageSize.height
}

/** Midpoint quadratic Bézier, which rounds off the corners a lineTo() chain would leave. */
internal fun List<Offset>.toSmoothedPath(): Path {
    val path = Path()
    val first = firstOrNull() ?: return path
    path.moveTo(first.x, first.y)
    // Zero-length segment so a tap paints a round-capped dot.
    path.lineTo(first.x + DOT_EPSILON, first.y)
    for (index in 1 until size) {
        val previous = this[index - 1]
        val point = this[index]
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
