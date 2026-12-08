/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.securebackup.impl.tools

import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer

/**
 * When a valid recovery key is entered at once in the empty field (i.e. it has been pasted), remove its whitespaces for a
 * better rendering. Otherwise keep the text as entered by the user, it may contain spaces (e.g. a passphrase).
 */
class RecoveryKeyInputTransformation(
    private val recoveryKeyTools: RecoveryKeyTools,
) : InputTransformation {
    override fun TextFieldBuffer.transformInput() {
        if (originalText.isNotEmpty()) return
        val newText = toString()
        if (recoveryKeyTools.isRecoveryKeyFormatValid(newText)) {
            val sanitized = newText.replace("\\s+".toRegex(), "")
            if (sanitized != newText) {
                replace(0, length, sanitized)
            }
        }
    }
}
