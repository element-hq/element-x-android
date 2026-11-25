/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.markup

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PaintingStyle
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin

/** Composites the strokes onto [source] at its own resolution, replaying the paths untransformed. */
fun MarkupState.renderToBitmap(source: ImageBitmap): ImageBitmap {
    val output = ImageBitmap(imageSize.width, imageSize.height, ImageBitmapConfig.Argb8888)
    val canvas = Canvas(output)
    canvas.drawImage(source, Offset.Zero, Paint())
    val paint = Paint().apply {
        isAntiAlias = true
        style = PaintingStyle.Stroke
        strokeCap = StrokeCap.Round
        strokeJoin = StrokeJoin.Round
    }
    val effects = MarkupEffects(source)
    val bounds = Size(imageSize.width.toFloat(), imageSize.height.toFloat())
    strokes.forEach { stroke ->
        paint.strokeWidth = stroke.width
        effects.brushFor(stroke.tool).applyTo(bounds, paint, 1f)
        canvas.drawPath(stroke.path, paint)
    }
    return output
}
