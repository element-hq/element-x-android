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

/** The longest file name most file systems accept, in bytes of its UTF-8 encoding. */
internal const val MAX_FILE_NAME_BYTES = 255

/** Extensions longer than this are not worth keeping when the name has to be shortened. */
private const val MAX_KEPT_EXTENSION_BYTES = 16

/**
 * Shortens this file name to at most [maxBytes] bytes of UTF-8, so it can be created on disk.
 * The extension is kept when it is short enough, and characters are never split.
 */
internal fun String.truncateFileName(maxBytes: Int = MAX_FILE_NAME_BYTES): String {
    if (utf8Size() <= maxBytes) return this
    val dotIndex = lastIndexOf('.')
    val suffix = if (dotIndex > 0) substring(dotIndex) else ""
    val keptSuffix = suffix.takeIf { it.utf8Size() <= MAX_KEPT_EXTENSION_BYTES }.orEmpty()
    val base = if (keptSuffix.isEmpty()) this else substring(0, dotIndex)
    return base.truncateUtf8(maxBytes - keptSuffix.utf8Size()) + keptSuffix
}

private fun String.utf8Size(): Int = toByteArray(Charsets.UTF_8).size

private fun String.truncateUtf8(maxBytes: Int): String {
    val builder = StringBuilder()
    var bytes = 0
    var index = 0
    while (index < length) {
        val codePoint = codePointAt(index)
        val chars = Character.charCount(codePoint)
        val codePointBytes = substring(index, index + chars).utf8Size()
        if (bytes + codePointBytes > maxBytes) break
        builder.appendCodePoint(codePoint)
        bytes += codePointBytes
        index += chars
    }
    return builder.toString()
}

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
    /**
     * A nested directory, for work that needs a space of its own. It lives and dies with this one,
     * so only the outermost [delete] is needed.
     */
    fun newChild(): TempDirectory = TempDirectory(File(directory, UUID.randomUUID().toString()))

    /** A new, empty file inside this directory. */
    fun newFile(extension: String? = null): File {
        // Creates the directories only if needed
        directory.mkdirs()
        return File.createTempFile(UUID.randomUUID().toString(), extension?.let { ".$it" }, directory)
    }

    /**
     * A new file with exactly this [name]. Used where the name matters to the recipient, such as
     * the file an upload is finally sent as. One per directory: take a [newChild] for each.
     *
     * @param name the name of the file, usually taken from a uri.
     * @param fallbackName the name to use when [name] is null or unusable. The recipient sees it, so keep it readable.
     */
    fun newFileNamed(name: String?, fallbackName: String = FallbackFileNames.FILE): File {
        // Creates the directories only if needed
        directory.mkdirs()
        // Only the last segment, and never one that resolves to a directory: a name taken from a
        // uri must neither climb out of the directory nor land on it.
        val safeName = name?.toSafeFileName() ?: fallbackName.toSafeFileName() ?: FallbackFileNames.FILE
        return File(directory, safeName)
    }

    private fun String.toSafeFileName(): String? {
        return File(this).name
            .takeUnless { it.isBlank() || it == "." || it == ".." }
            ?.truncateFileName()
    }

    /** Removes the directory and everything in it. Safe to call more than once. */
    fun delete() {
        directory.deleteRecursively()
    }
}
