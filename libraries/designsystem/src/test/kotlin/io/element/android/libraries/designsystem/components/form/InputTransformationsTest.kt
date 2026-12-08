/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.designsystem.components.form

import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldState
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class InputTransformationsTest {
    @Test
    fun `StripLineSeparatorsInputTransformation removes line separators`() {
        assertThat(StripLineSeparatorsInputTransformation.apply("a\nb\r\nc")).isEqualTo("abc")
        assertThat(StripLineSeparatorsInputTransformation.apply("abc")).isEqualTo("abc")
        assertThat(StripLineSeparatorsInputTransformation.apply("\n\r")).isEqualTo("")
    }

    @Test
    fun `DigitsOnlyInputTransformation keeps only digits`() {
        assertThat(DigitsOnlyInputTransformation.apply("1a2 b3-")).isEqualTo("123")
        assertThat(DigitsOnlyInputTransformation.apply("123")).isEqualTo("123")
        assertThat(DigitsOnlyInputTransformation.apply("abc")).isEqualTo("")
    }

    @Test
    fun `LowercaseInputTransformation converts the input to lowercase`() {
        assertThat(LowercaseInputTransformation.apply("My-Room_42")).isEqualTo("my-room_42")
        assertThat(LowercaseInputTransformation.apply("my-room")).isEqualTo("my-room")
        assertThat(LowercaseInputTransformation.apply("")).isEqualTo("")
    }

    private fun InputTransformation.apply(text: String): String {
        val state = TextFieldState()
        state.edit {
            append(text)
            with(this@apply) { transformInput() }
        }
        return state.text.toString()
    }
}
