/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.markup

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PaintingStyle
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import kotlin.math.max

/**
 * Draws [strokes] onto this canvas at [source]'s resolution.
 *
 * The caller owns both the canvas and its bitmap. [source] must be the *clean* image: it sizes the
 * strokes and feeds the blur, so passing the bitmap being drawn into would let a blur stroke sample
 * the pen ink already laid down, which the on-screen canvas never does.
 */
fun Canvas.drawMarkup(strokes: List<MarkupStroke>, source: ImageBitmap) {
    if (strokes.isEmpty()) return
    val longestSide = max(source.width, source.height).toFloat()
    val effects = MarkupEffects(source)
    val bounds = Size(source.width.toFloat(), source.height.toFloat())
    val paint = Paint().apply {
        isAntiAlias = true
        style = PaintingStyle.Stroke
        strokeCap = StrokeCap.Round
        strokeJoin = StrokeJoin.Round
    }
    strokes.forEach { stroke ->
        paint.strokeWidth = stroke.width * longestSide
        effects.brushFor(stroke.tool).applyTo(bounds, paint, 1f)
        drawPath(stroke.pathAt(longestSide), paint)
    }
}
