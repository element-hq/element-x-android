/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.markup

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.IntSize
import kotlinx.collections.immutable.ImmutableList
import kotlin.math.max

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
