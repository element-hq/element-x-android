/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.securebackup.impl.tools

import androidx.compose.foundation.text.input.TextFieldState
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class RecoveryKeyOutputTransformationTest {
    @Test
    fun `transformOutput inserts a space every 4 characters`() {
        assertThat(transform("")).isEqualTo("")
        assertThat(transform("a")).isEqualTo("a")
        assertThat(transform("abc")).isEqualTo("abc")
        assertThat(transform("abcd")).isEqualTo("abcd")
        assertThat(transform("abcde")).isEqualTo("abcd e")
        assertThat(transform("abcdefgh")).isEqualTo("abcd efgh")
        assertThat(transform("abcdefghi")).isEqualTo("abcd efgh i")
    }

    @Test
    fun `transformOutput formats a full recovery key`() {
        val formattedKey = "EsTM njec uHYA yHmh dQdW Nj4o bNRU 9jMN XGMc KUNM UFr5 R8GY"
        assertThat(transform(formattedKey.replace(" ", ""))).isEqualTo(formattedKey)
    }

    private fun transform(text: String): String {
        val state = TextFieldState(text)
        state.edit {
            with(RecoveryKeyOutputTransformation) { transformOutput() }
        }
        return state.text.toString()
    }
}
