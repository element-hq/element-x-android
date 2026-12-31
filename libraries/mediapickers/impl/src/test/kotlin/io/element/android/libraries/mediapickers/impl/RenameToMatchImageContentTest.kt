/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.mediapickers.impl

import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RenameToMatchImageContentTest {
    @get:Rule
    val tmpFolder = TemporaryFolder()

    @Test
    fun `a file whose name already matches its JPEG content is kept as is`() {
        val file = tmpFolder.newFile("photo.jpg").apply { writeBytes(jpegBytes()) }

        val result = renameToMatchImageContent(file)

        assertThat(result).isEqualTo(file)
        assertThat(file.exists()).isTrue()
    }

    @Test
    fun `a file whose name already matches its PNG content is kept as is`() {
        val file = tmpFolder.newFile("photo.png").apply { writeBytes(pngBytes()) }

        val result = renameToMatchImageContent(file)

        assertThat(result).isEqualTo(file)
        assertThat(file.exists()).isTrue()
    }

    @Test
    fun `a file with a jpg extension but PNG content is renamed to png`() {
        val file = tmpFolder.newFile("photo.jpg").apply { writeBytes(pngBytes()) }

        val result = renameToMatchImageContent(file)

        assertThat(result.name).isEqualTo("photo.png")
        assertThat(result.exists()).isTrue()
        assertThat(result.readBytes()).isEqualTo(pngBytes())
        assertThat(file.exists()).isFalse()
    }

    @Test
    fun `a file with a png extension but JPEG content is renamed to jpg`() {
        val file = tmpFolder.newFile("photo.png").apply { writeBytes(jpegBytes()) }

        val result = renameToMatchImageContent(file)

        assertThat(result.name).isEqualTo("photo.jpg")
        assertThat(result.exists()).isTrue()
        assertThat(result.readBytes()).isEqualTo(jpegBytes())
        assertThat(file.exists()).isFalse()
    }

    @Test
    fun `a file whose content cannot be sniffed is kept as is`() {
        val file = tmpFolder.newFile("photo.jpg").apply { writeBytes("not an image".encodeToByteArray()) }

        val result = renameToMatchImageContent(file)

        assertThat(result).isEqualTo(file)
        assertThat(file.exists()).isTrue()
    }

    private fun pngBytes(): ByteArray =
        // PNG signature followed by arbitrary content
        byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) + "png content".encodeToByteArray()

    private fun jpegBytes(): ByteArray =
        // JPEG start of image marker followed by arbitrary content
        byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()) + "jpeg content".encodeToByteArray()
}
