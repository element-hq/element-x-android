/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.markup

import com.google.common.truth.Truth.assertThat
import org.junit.Test

private const val BLACK = 0xFF000000.toInt()
private const val WHITE = 0xFFFFFFFF.toInt()

class BoxBlurTest {
    @Test
    fun `a flat image is unchanged`() {
        val pixels = IntArray(32 * 32) { WHITE }

        assertThat(pixels.boxBlurred(32, 32, radius = 4).toList()).containsExactlyElementsIn(pixels.toList())
    }

    @Test
    fun `a hard edge becomes a gradient`() {
        // Left half black, right half white.
        val pixels = IntArray(64 * 8) { WHITE.takeIf { _ -> it % 64 >= 32 } ?: BLACK }

        val blurred = pixels.boxBlurred(64, 8, radius = 6)

        // Sampling across the former edge must now be strictly increasing, not a step.
        val row = (26..37).map { x -> blurred[4 * 64 + x].red() }
        assertThat(row).isInOrder()
        assertThat(row.distinct().size).isGreaterThan(4)
    }

    @Test
    fun `blurring spreads a single bright pixel to its neighbours`() {
        val pixels = IntArray(32 * 32) { BLACK }
        pixels[16 * 32 + 16] = WHITE

        val blurred = pixels.boxBlurred(32, 32, radius = 3)

        assertThat(blurred[16 * 32 + 16].red()).isLessThan(WHITE.red())
        assertThat(blurred[16 * 32 + 17].red()).isGreaterThan(0)
    }

    @Test
    fun `a zero radius is a no-op`() {
        val pixels = IntArray(8 * 8) { it }

        assertThat(pixels.boxBlurred(8, 8, radius = 0)).isSameInstanceAs(pixels)
    }

    @Test
    fun `alpha is preserved for an opaque image`() {
        val pixels = IntArray(16 * 16) { if (it % 2 == 0) BLACK else WHITE }

        assertThat(pixels.boxBlurred(16, 16, radius = 2).all { it ushr 24 and 0xFF == 0xFF }).isTrue()
    }

    private fun Int.red() = this ushr 16 and 0xFF
}
