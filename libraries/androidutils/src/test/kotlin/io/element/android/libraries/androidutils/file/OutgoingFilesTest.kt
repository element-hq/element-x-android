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
    fun `newFileNamed keeps the name, and two of them cannot collide`() {
        val directory = anOutgoingFiles().newDirectory()

        val first = directory.newFileNamed("holiday snap.jpg")
        val second = directory.newFileNamed("holiday snap.jpg")

        assertThat(first.name).isEqualTo("holiday snap.jpg")
        assertThat(second.name).isEqualTo("holiday snap.jpg")
        assertThat(first.path).isNotEqualTo(second.path)
    }

    @Test
    fun `newFileNamed cannot be made to climb out of the directory`() {
        val directory = anOutgoingFiles().newDirectory()

        val climbing = directory.newFileNamed("../escaped.jpg")

        assertThat(climbing.canonicalPath).startsWith(temporaryFolder.root.resolve("temp/outgoing").canonicalPath)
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
