/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.markup

import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize

internal fun Modifier.imageSemantics(contentDescription: String?): Modifier =
    if (contentDescription == null) {
        this
    } else {
        semantics {
            this.contentDescription = contentDescription
            role = Role.Image
        }
    }

/** One place where image and strokes meet, so a preview can't drift from the canvas or the export. */
internal fun DrawScope.drawMarkupScene(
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

internal fun DrawScope.drawStroke(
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
