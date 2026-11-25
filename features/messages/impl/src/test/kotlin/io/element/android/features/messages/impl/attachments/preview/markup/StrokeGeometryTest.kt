/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.attachments.preview.markup

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntSize
import com.google.common.truth.Truth.assertThat
import io.element.android.features.messages.impl.attachments.preview.imageeditor.AttachmentImageEdits
import io.element.android.features.messages.impl.attachments.preview.imageeditor.NormalizedCropRect
import io.element.android.libraries.markup.MarkupStroke
import io.element.android.libraries.markup.MarkupTool
import org.junit.Test

class StrokeGeometryTest {
    private val originalSize = IntSize(width = 4000, height = 3000)

    private fun strokeAt(point: Offset) = MarkupStroke(
        points = listOf(point),
        tool = MarkupTool.Pen(Color.Red),
        width = 0.01f,
    )

    @Test
    fun `identity edits leave strokes unchanged`() {
        val geometry = StrokeGeometry.of(AttachmentImageEdits(), originalSize)
        val stroke = strokeAt(Offset(0.25f, 0.5f))

        val displayed = geometry.toDisplay(listOf(stroke)).single()

        assertThat(displayed.points.single().x).isWithin(0.0001f).of(0.25f)
        assertThat(displayed.points.single().y).isWithin(0.0001f).of(0.5f)
        assertThat(displayed.width).isWithin(0.0001f).of(0.01f)
    }

    @Test
    fun `one clockwise quarter turn sends the top left corner to the top right`() {
        // rotationQuarterTurns is applied as postRotate(turns * 90), i.e. clockwise.
        val geometry = StrokeGeometry.of(AttachmentImageEdits(rotationQuarterTurns = 1), originalSize)

        val displayed = geometry.toDisplay(listOf(strokeAt(Offset.Zero))).single()

        // Transformed image is 3000x4000, longest side 4000: x = 3000/4000, y = 0.
        assertThat(displayed.points.single().x).isWithin(0.0001f).of(0.75f)
        assertThat(displayed.points.single().y).isWithin(0.0001f).of(0f)
    }

    @Test
    fun `cropping rescales strokes to the crop's longest side`() {
        val edits = AttachmentImageEdits(
            cropRect = NormalizedCropRect(left = 0f, top = 0f, right = 0.5f, bottom = 0.5f),
        )
        val geometry = StrokeGeometry.of(edits, originalSize)

        // The crop is 2000x1500; a point at a quarter of the original long side is now half of it.
        val displayed = geometry.toDisplay(listOf(strokeAt(Offset(0.25f, 0f)))).single()

        assertThat(displayed.points.single().x).isWithin(0.0001f).of(0.5f)
        assertThat(displayed.width).isWithin(0.0001f).of(0.02f)
    }

    @Test
    fun `display and original round-trip under every orientation and a crop`() {
        val point = Offset(0.3f, 0.4f)
        for (turns in 0..3) {
            for (flipH in listOf(false, true)) {
                for (flipV in listOf(false, true)) {
                    val edits = AttachmentImageEdits(
                        rotationQuarterTurns = turns,
                        isFlippedHorizontally = flipH,
                        isFlippedVertically = flipV,
                        cropRect = NormalizedCropRect(left = 0.1f, top = 0.2f, right = 0.9f, bottom = 0.8f),
                    )
                    val geometry = StrokeGeometry.of(edits, originalSize)
                    val stroke = strokeAt(point)

                    val roundTripped = geometry.toOriginal(geometry.toDisplay(listOf(stroke))).single()

                    assertThat(roundTripped.points.single().x).isWithin(0.0005f).of(point.x)
                    assertThat(roundTripped.points.single().y).isWithin(0.0005f).of(point.y)
                    assertThat(roundTripped.width).isWithin(0.0005f).of(stroke.width)
                }
            }
        }
    }

    @Test
    fun `mapping an empty list is a no-op`() {
        val geometry = StrokeGeometry.of(AttachmentImageEdits(), originalSize)

        assertThat(geometry.toDisplay(emptyList())).isEmpty()
    }
}
