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
    fun `edited file name keeps the base name and uses the exported extension`() {
        assertThat(editedFileName("photo.jpg", "jpeg")).isEqualTo("photo.jpeg")
        assertThat(editedFileName("IMG_1234.heic", "jpeg")).isEqualTo("IMG_1234.jpeg")
        assertThat(editedFileName("a.b.png", "png")).isEqualTo("a.b.png")
        assertThat(editedFileName("noext", "png")).isEqualTo("noext.png")
        assertThat(editedFileName("foo.v2/photo", "jpeg")).isEqualTo("photo.jpeg")
        assertThat(editedFileName("foo.v2/photo.heic", "jpeg")).isEqualTo("photo.jpeg")
    }

    @Test
    fun `edited file name falls back to image when there is no usable base name`() {
        assertThat(editedFileName("", "jpeg")).isEqualTo("image.jpeg")
        assertThat(editedFileName(".jpg", "jpeg")).isEqualTo("image.jpeg")
        assertThat(editedFileName("  ", "png")).isEqualTo("image.png")
    }
}
