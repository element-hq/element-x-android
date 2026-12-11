/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.markup

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.IntSize
import com.google.common.truth.Truth.assertThat
import org.junit.Test

private const val TOLERANCE = 0.01f

class ImageTransformTest {
    @Test
    fun `landscape image in portrait canvas is width constrained`() {
        val transform = ImageTransform.fit(canvas = Size(1000f, 2000f), image = IntSize(4000, 2000))

        assertThat(transform.scale).isWithin(TOLERANCE).of(0.25f)
        assertThat(transform.offset.x).isWithin(TOLERANCE).of(0f)
        // 2000 - (2000 * 0.25) = 1500 of slack, split top and bottom.
        assertThat(transform.offset.y).isWithin(TOLERANCE).of(750f)
    }

    @Test
    fun `portrait image in landscape canvas is height constrained`() {
        val transform = ImageTransform.fit(canvas = Size(2000f, 1000f), image = IntSize(2000, 4000))

        assertThat(transform.scale).isWithin(TOLERANCE).of(0.25f)
        assertThat(transform.offset.y).isWithin(TOLERANCE).of(0f)
        assertThat(transform.offset.x).isWithin(TOLERANCE).of(750f)
    }

    @Test
    fun `canvas centre maps to image centre`() {
        val image = IntSize(4032, 3024)
        val transform = ImageTransform.fit(canvas = Size(1080f, 1920f), image = image)

        val centre = transform.canvasToImage(Offset(540f, 960f))

        assertThat(centre.x).isWithin(TOLERANCE).of(image.width / 2f)
        assertThat(centre.y).isWithin(TOLERANCE).of(image.height / 2f)
    }

    @Test
    fun `a brush width in canvas pixels scales up for a larger image`() {
        val transform = ImageTransform.fit(canvas = Size(1000f, 2000f), image = IntSize(4000, 2000))

        // 12 canvas px at a 0.25 scale has to be 48 image px to look the same on screen.
        assertThat(transform.canvasToImageLength(12f)).isWithin(TOLERANCE).of(48f)
    }

    @Test
    fun `degenerate sizes fall back to identity`() {
        assertThat(ImageTransform.fit(Size.Zero, IntSize(100, 100))).isEqualTo(ImageTransform.Identity)
        assertThat(ImageTransform.fit(Size(100f, 100f), IntSize.Zero)).isEqualTo(ImageTransform.Identity)
    }
}
