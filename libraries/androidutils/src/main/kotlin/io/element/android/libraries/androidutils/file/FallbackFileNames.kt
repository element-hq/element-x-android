/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.androidutils.file

/**
 * Base names given to an outgoing file when its source has no usable name.
 *
 * The name of a sent file is what the recipient sees as the body of the message, so these must stay readable.
 */
object FallbackFileNames {
    const val IMAGE = "image"
    const val PHOTO = "photo"
    const val VIDEO = "video"
    const val AUDIO = "audio"
    const val FILE = "file"
}
