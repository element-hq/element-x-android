/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.markup

import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.IntSize
import kotlin.math.min

/** Maps between canvas and source-image coordinates. */
@Immutable
internal data class ImageTransform(
    val scale: Float,
    val offset: Offset,
) {
    fun canvasToImage(point: Offset): Offset = (point - offset) / scale

    fun canvasToImageLength(length: Float): Float = length / scale

    companion object {
        val Identity = ImageTransform(scale = 1f, offset = Offset.Zero)

        /** ContentScale.Fit: [image] centred and letterboxed inside [canvas]. */
        fun fit(canvas: Size, image: IntSize): ImageTransform {
            val isCanvasEmpty = canvas.width <= 0f || canvas.height <= 0f
            val isImageEmpty = image.width <= 0 || image.height <= 0
            if (isCanvasEmpty || isImageEmpty) return Identity
            val scale = min(canvas.width / image.width, canvas.height / image.height)
            return ImageTransform(
                scale = scale,
                offset = Offset(
                    x = (canvas.width - image.width * scale) / 2f,
                    y = (canvas.height - image.height * scale) / 2f,
                ),
            )
        }
    }
}
