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

private val IMAGE = IntSize(1000, 500)

class MarkupStrokeTest {
    @Test
    fun `a stroke on the image is kept`() {
        assertThat(strokeThrough(listOf(Offset(10f, 10f), Offset(900f, 400f))).touches(IMAGE)).isTrue()
    }

    @Test
    fun `a stroke entirely in the letterbox above the image is dropped`() {
        assertThat(strokeThrough(listOf(Offset(100f, -80f), Offset(400f, -10f))).touches(IMAGE)).isFalse()
    }

    @Test
    fun `a stroke entirely past the right edge is dropped`() {
        assertThat(strokeThrough(listOf(Offset(1200f, 100f), Offset(1500f, 200f))).touches(IMAGE)).isFalse()
    }

    @Test
    fun `a stroke that crosses the edge is kept`() {
        assertThat(strokeThrough(listOf(Offset(-200f, 250f), Offset(300f, 250f))).touches(IMAGE)).isTrue()
    }

    @Test
    fun `a stroke exactly on the edge is kept`() {
        assertThat(strokeThrough(listOf(Offset(1000f, 500f))).touches(IMAGE)).isTrue()
    }

    private fun strokeThrough(points: List<Offset>) = MarkupStroke(
        points = points,
        tool = MarkupTool.Pen(Color.Red),
        width = 4f,
    )
}
