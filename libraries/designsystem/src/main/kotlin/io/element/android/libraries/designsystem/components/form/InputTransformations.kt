/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.designsystem.components.form

import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer

/**
 * Remove any line separator from the input, which can happen when pasting values in a single line text field.
 */
object StripLineSeparatorsInputTransformation : InputTransformation {
    override fun TextFieldBuffer.transformInput() {
        removeCharacters { it == '\n' || it == '\r' }
    }
}

/**
 * Remove any character which is not a digit from the input.
 */
object DigitsOnlyInputTransformation : InputTransformation {
    override fun TextFieldBuffer.transformInput() {
        removeCharacters { !it.isDigit() }
    }
}

/**
 * Convert the input to lowercase. Each character is replaced in place, iterating backward, so that the cursor position is kept.
 */
object LowercaseInputTransformation : InputTransformation {
    override fun TextFieldBuffer.transformInput() {
        for (index in length - 1 downTo 0) {
            val char = charAt(index)
            val lowercase = char.lowercase()
            if (lowercase != char.toString()) {
                replace(index, index + 1, lowercase)
            }
        }
    }
}

/**
 * Remove all the characters matching [predicate] from the buffer, iterating backward so that indices stay valid.
 */
fun TextFieldBuffer.removeCharacters(predicate: (Char) -> Boolean) {
    for (index in length - 1 downTo 0) {
        if (predicate(charAt(index))) {
            replace(index, index + 1, "")
        }
    }
}
