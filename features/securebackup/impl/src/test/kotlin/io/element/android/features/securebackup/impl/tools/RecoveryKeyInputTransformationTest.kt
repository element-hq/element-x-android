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

class RecoveryKeyInputTransformationTest {
    private val sut = RecoveryKeyInputTransformation(RecoveryKeyTools())

    @Test
    fun `a recovery key entered in the empty field loses its spaces`() {
        assertThat(enter(initialText = "", newText = A_FORMATTED_RECOVERY_KEY)).isEqualTo(A_FORMATTED_RECOVERY_KEY.replace(" ", ""))
    }

    @Test
    fun `a recovery key entered in a non empty field keeps its spaces`() {
        assertThat(enter(initialText = "E", newText = A_FORMATTED_RECOVERY_KEY)).isEqualTo(A_FORMATTED_RECOVERY_KEY)
    }

    @Test
    fun `a passphrase entered in the empty field keeps its spaces`() {
        assertThat(enter(initialText = "", newText = "a passphrase")).isEqualTo("a passphrase")
    }

    private fun enter(initialText: String, newText: String): String {
        val state = TextFieldState(initialText)
        state.edit {
            replace(0, length, newText)
            with(sut) { transformInput() }
        }
        return state.text.toString()
    }

    private companion object {
        const val A_FORMATTED_RECOVERY_KEY = "EsTM njec uHYA yHmh dQdW Nj4o bNRU 9jMN XGMc KUNM UFr5 R8GY"
    }
}
