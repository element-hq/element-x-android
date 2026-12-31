/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.attachments.preview.imageeditor

import com.google.common.truth.Truth.assertThat
import io.element.android.libraries.core.mimetype.MimeTypes
import org.junit.Test

class DefaultAttachmentImageEditorTest {
    @Test
    fun `exported mime type preserves png`() {
        assertThat(exportedMimeTypeFor(MimeTypes.Png)).isEqualTo(MimeTypes.Png)
    }

    @Test
    fun `exported mime type normalizes non-png images to jpeg`() {
        assertThat(exportedMimeTypeFor("image/heic")).isEqualTo(MimeTypes.Jpeg)
    }

    @Test
    fun `compressed export caps the longest side`() {
        // 8000 -> 4000: halving again would land under the cap.
        assertThat(exportSampleSize(width = 8000, height = 6000, compressImages = true)).isEqualTo(2)
    }

    @Test
    fun `compressed export leaves an image under the cap alone`() {
        assertThat(exportSampleSize(width = 2000, height = 1500, compressImages = true)).isEqualTo(1)
    }

    @Test
    fun `an uncompressed image keeps the exact original resolution`() {
        // Nothing downstream resizes it — a file-send, or optimisation turned off — so halving
        // here would be the only thing losing pixels.
        assertThat(exportSampleSize(width = 8000, height = 6000, compressImages = false)).isEqualTo(1)
        assertThat(exportSampleSize(width = 12_000, height = 9_000, compressImages = false)).isEqualTo(1)
    }

    @Test
    fun `the markup surface is sampled down to the cap, not up to it`() {
        // 4000 used to decode whole, at ~48MB; it now lands at 2000.
        assertThat(markupSampleSize(4000)).isEqualTo(2)
        assertThat(markupSampleSize(4095)).isEqualTo(2)
        assertThat(markupSampleSize(8192)).isEqualTo(4)
    }

    @Test
    fun `an image already under the markup cap is decoded whole`() {
        assertThat(markupSampleSize(2048)).isEqualTo(1)
        assertThat(markupSampleSize(1024)).isEqualTo(1)
        assertThat(markupSampleSize(0)).isEqualTo(1)
    }

    @Test
    fun `unreadable bounds fall back to a full decode`() {
        assertThat(exportSampleSize(width = -1, height = -1, compressImages = true)).isEqualTo(1)
    }

    @Test
    fun `export size is the source size when nothing is cropped`() {
        val crop = exportCropRect(4000, 3000, AttachmentImageEdits())

        assertThat(crop.width()).isEqualTo(4000)
        assertThat(crop.height()).isEqualTo(3000)
    }

    @Test
    fun `a quarter turn swaps the exported dimensions`() {
        val crop = exportCropRect(4000, 3000, AttachmentImageEdits(rotationQuarterTurns = 1))

        assertThat(crop.width()).isEqualTo(3000)
        assertThat(crop.height()).isEqualTo(4000)
    }

    @Test
    fun `three quarter turns swap them too`() {
        val crop = exportCropRect(4000, 3000, AttachmentImageEdits(rotationQuarterTurns = 3))

        assertThat(crop.width()).isEqualTo(3000)
        assertThat(crop.height()).isEqualTo(4000)
    }

    @Test
    fun `a half turn keeps them`() {
        val crop = exportCropRect(4000, 3000, AttachmentImageEdits(rotationQuarterTurns = 2))

        assertThat(crop.width()).isEqualTo(4000)
        assertThat(crop.height()).isEqualTo(3000)
    }

    @Test
    fun `the crop is measured against the rotated image, not the source`() {
        // Left half of a 4000x3000 turned on its side: 3000 wide becomes 1500.
        val crop = exportCropRect(
            sourceWidth = 4000,
            sourceHeight = 3000,
            edits = AttachmentImageEdits(
                rotationQuarterTurns = 1,
                cropRect = NormalizedCropRect(left = 0f, top = 0f, right = 0.5f, bottom = 1f),
            ),
        )

        assertThat(crop.width()).isEqualTo(1500)
        assertThat(crop.height()).isEqualTo(4000)
    }

    @Test
    fun `flips do not change the exported size`() {
        val crop = exportCropRect(
            sourceWidth = 4000,
            sourceHeight = 3000,
            edits = AttachmentImageEdits(isFlippedHorizontally = true, isFlippedVertically = true),
        )

        assertThat(crop.width()).isEqualTo(4000)
        assertThat(crop.height()).isEqualTo(3000)
    }
}
