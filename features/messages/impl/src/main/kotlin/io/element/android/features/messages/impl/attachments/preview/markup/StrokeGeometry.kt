/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.attachments.preview.markup

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import io.element.android.features.messages.impl.attachments.preview.imageeditor.AttachmentImageEdits
import io.element.android.features.messages.impl.attachments.preview.imageeditor.toPixelRect
import io.element.android.libraries.markup.MarkupStroke
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Strokes are stored normalized against the original image, before rotate/flip/crop; markup draws
 * on the edited image. This maps between the two, in the same order [AttachmentImageEdits] is
 * applied to the pixels: flips, then rotation, then crop.
 */
internal class StrokeGeometry private constructor(
    private val sourceWidth: Float,
    private val sourceHeight: Float,
    private val sourceLongest: Float,
    private val turns: Int,
    private val flipHorizontally: Boolean,
    private val flipVertically: Boolean,
    private val cropLeft: Float,
    private val cropTop: Float,
    private val displayLongest: Float,
) {
    private val widthScale = sourceLongest / displayLongest

    fun toDisplay(strokes: List<MarkupStroke>): List<MarkupStroke> = strokes.map { stroke ->
        stroke.copy(
            points = stroke.points.map(::pointToDisplay),
            width = stroke.width * widthScale,
        )
    }

    fun toOriginal(strokes: List<MarkupStroke>): List<MarkupStroke> = strokes.map { stroke ->
        stroke.copy(
            points = stroke.points.map(::pointToOriginal),
            width = stroke.width / widthScale,
        )
    }

    private fun pointToDisplay(normalized: Offset): Offset {
        var x = normalized.x * sourceLongest
        var y = normalized.y * sourceLongest
        if (flipHorizontally) x = sourceWidth - x
        if (flipVertically) y = sourceHeight - y
        val rotated = when (turns) {
            1 -> Offset(sourceHeight - y, x)
            2 -> Offset(sourceWidth - x, sourceHeight - y)
            3 -> Offset(y, sourceWidth - x)
            else -> Offset(x, y)
        }
        return Offset(
            x = (rotated.x - cropLeft) / displayLongest,
            y = (rotated.y - cropTop) / displayLongest,
        )
    }

    private fun pointToOriginal(normalized: Offset): Offset {
        val px = normalized.x * displayLongest + cropLeft
        val py = normalized.y * displayLongest + cropTop
        val unrotated = when (turns) {
            1 -> Offset(py, sourceHeight - px)
            2 -> Offset(sourceWidth - px, sourceHeight - py)
            3 -> Offset(sourceWidth - py, px)
            else -> Offset(px, py)
        }
        var x = unrotated.x
        var y = unrotated.y
        if (flipHorizontally) x = sourceWidth - x
        if (flipVertically) y = sourceHeight - y
        return Offset(x = x / sourceLongest, y = y / sourceLongest)
    }

    companion object {
        fun of(edits: AttachmentImageEdits, originalSize: IntSize): StrokeGeometry {
            val width = originalSize.width.toFloat()
            val height = originalSize.height.toFloat()
            val turns = (edits.rotationQuarterTurns % 4 + 4) % 4
            val transformedWidth = if (turns % 2 == 1) height else width
            val transformedHeight = if (turns % 2 == 1) width else height
            val crop = edits.cropRect.toPixelRect(
                imageWidth = transformedWidth.roundToInt(),
                imageHeight = transformedHeight.roundToInt(),
            )
            return StrokeGeometry(
                sourceWidth = width,
                sourceHeight = height,
                sourceLongest = max(width, height),
                turns = turns,
                flipHorizontally = edits.isFlippedHorizontally,
                flipVertically = edits.isFlippedVertically,
                cropLeft = crop.left.toFloat(),
                cropTop = crop.top.toFloat(),
                displayLongest = max(crop.width(), crop.height()).toFloat(),
            )
        }
    }
}
