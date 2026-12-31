/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.androidutils.file

import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OutgoingFilesTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private fun anOutgoingFiles() = OutgoingFiles(cacheDirectory = temporaryFolder.root)

    @Test
    fun `each directory is its own`() {
        val sut = anOutgoingFiles()

        val first = sut.newDirectory().newFile()
        val second = sut.newDirectory().newFile()

        assertThat(first.parentFile).isNotEqualTo(second.parentFile)
    }

    @Test
    fun `files are laid down under the swept root`() {
        val file = anOutgoingFiles().newDirectory().newFile(extension = "jpg")

        assertThat(file.exists()).isTrue()
        assertThat(file.extension).isEqualTo("jpg")
        assertThat(file.canonicalPath).startsWith(temporaryFolder.root.resolve("temp/outgoing").canonicalPath)
    }

    @Test
    fun `newFileNamed keeps the name, and children keep two of them apart`() {
        val directory = anOutgoingFiles().newDirectory()

        val first = directory.newChild().newFileNamed("holiday snap.jpg")
        val second = directory.newChild().newFileNamed("holiday snap.jpg")

        assertThat(first.name).isEqualTo("holiday snap.jpg")
        assertThat(second.name).isEqualTo("holiday snap.jpg")
        assertThat(first.path).isNotEqualTo(second.path)
    }

    @Test
    fun `a child is removed with its parent`() {
        val directory = anOutgoingFiles().newDirectory()
        val child = directory.newChild()
        val file = child.newFileNamed("photo.jpg").apply { writeText("bytes") }

        directory.delete()

        assertThat(file.exists()).isFalse()
    }

    @Test
    fun `newFileNamed puts the file straight in its directory`() {
        val child = anOutgoingFiles().newDirectory().newChild()

        val file = child.newFileNamed("photo.jpg").apply { writeText("bytes") }

        // No directory of its own: the files of one media sit together.
        assertThat(file.parentFile?.listFiles()?.map { it.name }).containsExactly("photo.jpg")
    }

    @Test
    fun `newFileNamed cannot be made to climb out of the directory`() {
        val directory = anOutgoingFiles().newDirectory()

        val climbing = directory.newChild().newFileNamed("../escaped.jpg")

        assertThat(climbing.canonicalPath).startsWith(temporaryFolder.root.resolve("temp/outgoing").canonicalPath)
    }

    @Test
    fun `newFileNamed never returns a path that is a directory`() {
        val directory = anOutgoingFiles().newDirectory()

        // A content provider is free to report any DISPLAY_NAME, and these all resolve to a directory.
        for (name in listOf("..", ".", "", "   ", "foo/..")) {
            val file = directory.newFileNamed(name)

            assertThat(file.isDirectory).isFalse()
            assertThat(file.name).isEqualTo(FallbackFileNames.FILE)
            file.writeText("x")
            assertThat(file.isFile).isTrue()
        }
    }

    @Test
    fun `newFileNamed uses the fallback name when there is no usable name`() {
        val directory = anOutgoingFiles().newDirectory()

        assertThat(directory.newChild().newFileNamed(null, fallbackName = "image.jpeg").name).isEqualTo("image.jpeg")
        assertThat(directory.newChild().newFileNamed("..", fallbackName = "video.mp4").name).isEqualTo("video.mp4")
        assertThat(directory.newChild().newFileNamed(null, fallbackName = "").name).isEqualTo(FallbackFileNames.FILE)
        assertThat(directory.newChild().newFileNamed("holiday.jpg", fallbackName = "image.jpeg").name).isEqualTo("holiday.jpg")
    }

    @Test
    fun `newFileNamed shortens a name too long for the file system and keeps the extension`() {
        val directory = anOutgoingFiles().newDirectory()

        val file = directory.newFileNamed("a".repeat(300) + ".jpg")

        assertThat(file.name).isEqualTo("a".repeat(MAX_FILE_NAME_BYTES - 4) + ".jpg")
        file.writeText("x")
        assertThat(file.isFile).isTrue()
    }

    @Test
    fun `truncateFileName counts bytes and never splits a character`() {
        // Each "é" is 2 bytes, each emoji 4 bytes (a surrogate pair).
        assertThat("photo.jpg".truncateFileName()).isEqualTo("photo.jpg")
        assertThat("éééé.png".truncateFileName(maxBytes = 9)).isEqualTo("éé.png")
        assertThat("\uD83D\uDE00\uD83D\uDE00.png".truncateFileName(maxBytes = 10)).isEqualTo("\uD83D\uDE00.png")
        // An extension too long to be one is cut like the rest of the name.
        assertThat(("a." + "b".repeat(300)).truncateFileName().toByteArray().size).isEqualTo(MAX_FILE_NAME_BYTES)
        assertThat("a".repeat(300).truncateFileName()).isEqualTo("a".repeat(MAX_FILE_NAME_BYTES))
    }

    @Test
    fun `delete removes the directory and everything in it`() {
        val directory = anOutgoingFiles().newDirectory()
        val loose = directory.newFile(extension = "jpg")
        val nested = directory.newFileNamed("final.jpg").apply { writeText("x") }

        directory.delete()

        assertThat(loose.exists()).isFalse()
        assertThat(nested.exists()).isFalse()
        assertThat(loose.parentFile?.exists()).isFalse()
    }

    @Test
    fun `delete is safe to call twice`() {
        val directory = anOutgoingFiles().newDirectory()
        directory.newFile()

        directory.delete()
        directory.delete()
    }
}
