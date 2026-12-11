/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.attachments.preview.imageeditor

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import com.google.common.truth.Truth.assertThat
import io.element.android.libraries.markup.MarkupStroke
import io.element.android.libraries.markup.MarkupTool
import kotlinx.collections.immutable.persistentListOf
import org.junit.Test

class AttachmentImageEditsTest {
    @Test
    fun `rotate normalizes after a full turn`() {
        var edits = AttachmentImageEdits()
        repeat(4) {
            edits = edits.rotateAntiClockwise()
        }
        assertThat(edits.normalizedRotationQuarterTurns).isEqualTo(0)
        assertThat(edits.rotationDegrees).isEqualTo(0)
        assertThat(edits.hasChanges).isFalse()
    }

    @Test
    fun `rotate updates rotation and crop`() {
        val sut = AttachmentImageEdits(
            cropRect = NormalizedCropRect(
                left = 0.2f,
                top = 0.3f,
                right = 0.8f,
                bottom = 0.9f,
            ),
            rotationQuarterTurns = 0,
        )
        val result = sut.rotateAntiClockwise()
        assertThat(result.normalizedRotationQuarterTurns).isEqualTo(3)
        assertThat(result.rotationDegrees).isEqualTo(270)
        assertThat(result.cropRect.left).isWithin(0.0001f).of(0.3f)
        assertThat(result.cropRect.top).isWithin(0.0001f).of(0.2f)
        assertThat(result.cropRect.right).isWithin(0.0001f).of(0.9f)
        assertThat(result.cropRect.bottom).isWithin(0.0001f).of(0.8f)
        assertThat(result.hasChanges).isTrue()
    }

    @Test
    fun `flip horizontally updates crop and change tracking`() {
        val sut = AttachmentImageEdits(
            cropRect = NormalizedCropRect(
                left = 0.1f,
                top = 0.3f,
                right = 0.6f,
                bottom = 0.9f,
            )
        )
        val result = sut.flipHorizontally()
        assertThat(result.isFlippedHorizontally).isTrue()
        assertThat(result.cropRect.left).isWithin(0.0001f).of(0.4f)
        assertThat(result.cropRect.right).isWithin(0.0001f).of(0.9f)
        assertThat(result.cropRect.top).isWithin(0.0001f).of(0.3f)
        assertThat(result.cropRect.bottom).isWithin(0.0001f).of(0.9f)
        assertThat(result.hasChanges).isTrue()
    }

    @Test
    fun `flip vertical twice resets to default state`() {
        val edits = AttachmentImageEdits().flipVertically().flipVertically()
        assertThat(edits.isFlippedVertically).isFalse()
        assertThat(edits.hasChanges).isFalse()
    }

    @Test
    fun `flip horizontally twice resets to default state`() {
        val edits = AttachmentImageEdits().flipHorizontally().flipHorizontally()
        assertThat(edits.isFlippedVertically).isFalse()
        assertThat(edits.hasChanges).isFalse()
    }

    @Test
    fun `strokes alone count as a change`() {
        val edits = AttachmentImageEdits(strokes = persistentListOf(aMarkupStroke()))

        assertThat(edits.hasChanges).isTrue()
    }

    @Test
    fun `rotating keeps the strokes untouched`() {
        val edits = AttachmentImageEdits(strokes = persistentListOf(aMarkupStroke()))

        // Strokes are anchored to the original, so the transform carries them, not a rewrite.
        assertThat(edits.rotateAntiClockwise().strokes).isEqualTo(edits.strokes)
    }

    @Test
    fun `reset clears the framing but keeps the drawings`() {
        val edits = AttachmentImageEdits(strokes = persistentListOf(aMarkupStroke()))
            .rotateAntiClockwise()
            .flipHorizontally()

        val reset = edits.resetTransforms()

        assertThat(reset.hasTransformChanges).isFalse()
        assertThat(reset.strokes).isEqualTo(edits.strokes)
        assertThat(reset.hasChanges).isTrue()
    }

    @Test
    fun `strokes are not transform changes`() {
        val edits = AttachmentImageEdits(strokes = persistentListOf(aMarkupStroke()))

        assertThat(edits.hasTransformChanges).isFalse()
        assertThat(edits.hasChanges).isTrue()
    }

    private fun aMarkupStroke() = MarkupStroke(
        points = listOf(Offset(0.1f, 0.1f), Offset(0.2f, 0.2f)),
        tool = MarkupTool.Pen(Color.Red),
        width = 0.01f,
    )
}
