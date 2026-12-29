/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.mediaupload.api

import android.net.Uri
import io.element.android.libraries.androidutils.file.TempDirectory

/**
 * Prepares a media file for upload: resizing, transcoding and stripping metadata that would leak information about the sender.
 */
interface MediaPreProcessor {
    /**
     * Given a [uri] and [mimeType], pre-processes the media before it's uploaded, resizing, transcoding, and removing sensitive info from its metadata.
     *
     * The source is only read, never deleted: whoever created it owns its lifetime. Everything
     * produced here is written into [into], and dies when the caller deletes it.
     *
     * @param uri the media to process.
     * @param mimeType the MIME type of that media.
     * @param into the directory every file produced here is written to; one media per directory.
     * @param mediaOptimizationConfig how aggressively the media should be compressed.
     * @return a [Result] with the [MediaUploadInfo] containing all the info needed to begin the upload.
     */
    suspend fun process(
        uri: Uri,
        mimeType: String,
        into: TempDirectory,
        mediaOptimizationConfig: MediaOptimizationConfig,
    ): Result<MediaUploadInfo>

    data class Failure(override val cause: Throwable?) : Exception(cause)
}
