/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.androidutils.file

import dev.zacsweers.metro.Inject
import io.element.android.libraries.di.CacheDirectory
import java.io.File
import java.util.UUID

/**
 * Temporary files for media on its way out of the app.
 *
 * Files are grouped into directories deleted as a unit, so a caller cannot leave an intermediate
 * artifact behind. Everything sits under one root the cache cleaner wipes at startup, which bounds
 * what a crash can strand.
 */
@Inject
class OutgoingFiles(
    @CacheDirectory private val cacheDirectory: File,
) {
    /** A fresh directory whose contents are deleted together. */
    fun newDirectory(): TempDirectory {
        val root = File(cacheDirectory, CACHE_PATH)
        return TempDirectory(File(root, UUID.randomUUID().toString()))
    }

    companion object {
        /** Where every outgoing file lives, relative to the cache directory. The cache cleaner wipes it at startup. */
        const val CACHE_PATH = "temp/outgoing"
    }
}

/** A set of temporary files sharing one lifetime, created by [OutgoingFiles.newDirectory]. */
class TempDirectory internal constructor(
    private val directory: File,
) {
    /** A new, empty file inside this directory. */
    fun newFile(extension: String? = null): File {
        directory.mkdirs()
        return File.createTempFile(UUID.randomUUID().toString(), extension?.let { ".$it" }, directory)
    }

    /**
     * A new file with exactly this [name], isolated so two of them cannot collide. Used where the
     * name matters to the recipient, such as the file an upload is finally sent as.
     */
    fun newFileNamed(name: String): File {
        // Its own subdirectory, so two files asking for the same name cannot overwrite each other.
        val parent = File(directory, UUID.randomUUID().toString()).apply { mkdirs() }
        // Only the last segment: a name taken from a uri must not climb out of the directory.
        return File(parent, File(name).name)
    }

    /** Removes the directory and everything in it. Safe to call more than once. */
    fun delete() {
        directory.deleteRecursively()
    }
}
