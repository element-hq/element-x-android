/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.markup

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntSize
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class MarkupStrokeTest {
    private val stroke = MarkupStroke(
        points = listOf(Offset(0f, 0f), Offset(0.5f, 0.25f)),
        tool = MarkupTool.Pen(Color.Red),
        width = 0.01f,
    )

    @Test
    fun `path is built in image pixels at the given scale`() {
        val bounds = stroke.pathAt(1000f).getBounds()

        assertThat(bounds.right).isWithin(1f).of(500f)
        assertThat(bounds.bottom).isWithin(1f).of(250f)
    }

    @Test
    fun `path is memoised per scale`() {
        val first = stroke.pathAt(1000f)

        assertThat(stroke.pathAt(1000f)).isSameInstanceAs(first)
        assertThat(stroke.pathAt(2000f)).isNotSameInstanceAs(first)
    }

    @Test
    fun `equality ignores the memoised path`() {
        val other = stroke.copy()
        stroke.pathAt(1000f)

        assertThat(stroke).isEqualTo(other)
        assertThat(stroke.hashCode()).isEqualTo(other.hashCode())
    }

    @Test
    fun `a stroke inside the image touches it`() {
        // 1200x900: normalized bounds are 1.0 x 0.75.
        assertThat(stroke.touches(IntSize(1200, 900))).isTrue()
    }

    @Test
    fun `a stroke wholly in the letterbox does not touch the image`() {
        val letterboxed = stroke.copy(points = listOf(Offset(0.2f, 0.9f), Offset(0.3f, 0.95f)))

        assertThat(letterboxed.touches(IntSize(1200, 900))).isFalse()
    }

    @Test
    fun `a single point still produces a dot`() {
        val dot = stroke.copy(points = listOf(Offset(0.5f, 0.5f)))

        assertThat(dot.pathAt(1000f).isEmpty).isFalse()
    }
}
