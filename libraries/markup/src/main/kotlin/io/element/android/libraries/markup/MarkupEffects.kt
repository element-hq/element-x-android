/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.markup

import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.scale
import kotlin.math.max
import kotlin.math.roundToInt

/** Resolves a [MarkupTool] to the [Brush] that paints it. */
internal class MarkupEffects(private val image: ImageBitmap) {
    private val blurBrush: Brush by lazy { buildBlurBrush() }

    fun brushFor(tool: MarkupTool): Brush = when (tool) {
        is MarkupTool.Pen -> SolidColor(tool.color)
        MarkupTool.Blur -> blurBrush
    }

    /**
     * Downscale, blur properly at that size, and let the shader scale it back. The
     * downscale is only a speed trick.
     */
    private fun buildBlurBrush(): Brush {
        val source = image.asAndroidBitmap()
        val working = source
            .scaledTo(BLUR_WORKING)
            .boxBlurred(BLUR_RADIUS)
        val shader = ImageShader(working.asImageBitmap(), TileMode.Clamp, TileMode.Clamp)
        // Strokes are drawn in image coordinates, so the shader only has to undo the downscale.
        shader.setLocalMatrix(
            Matrix().apply {
                setScale(
                    source.width.toFloat() / working.width,
                    source.height.toFloat() / working.height,
                )
            }
        )
        return ShaderBrush(shader)
    }
}

private fun Bitmap.scaledTo(longestSide: Int): Bitmap {
    val scale = longestSide / max(width, height).toFloat()
    if (scale >= 1f) return this
    return scale(
        width = (width * scale).roundToInt().coerceAtLeast(1),
        height = (height * scale).roundToInt().coerceAtLeast(1)
    )
}

/** Blur sigma as a fraction of the image's longest side: what the blur looks like. */
private const val BLUR_STRENGTH = 0.024f

/** Longest side the blur is computed at: what it costs, with the look held constant across it. */
private const val BLUR_WORKING = 512

private val BLUR_RADIUS = (BLUR_WORKING * BLUR_STRENGTH).roundToInt()
