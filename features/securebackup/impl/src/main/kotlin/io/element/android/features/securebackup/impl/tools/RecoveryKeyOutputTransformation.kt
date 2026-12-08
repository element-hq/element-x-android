/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.securebackup.impl.tools

import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.insert

private const val CHUNK_SIZE = 4

/**
 * Displays a recovery key by groups of [CHUNK_SIZE] characters separated by a space, without changing the text of the field.
 * The cursor position is mapped automatically by the text field.
 */
object RecoveryKeyOutputTransformation : OutputTransformation {
    override fun TextFieldBuffer.transformOutput() {
        // Insert the spaces starting from the end so that the positions of the remaining insertions are not shifted.
        var position = (length - 1) / CHUNK_SIZE * CHUNK_SIZE
        while (position > 0) {
            insert(position, " ")
            position -= CHUNK_SIZE
        }
    }
}
