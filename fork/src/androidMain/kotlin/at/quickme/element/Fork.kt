/*
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 */

package at.quickme.element

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color

fun forkVersion(nativeVersion: String): String = "$nativeVersion · git $revision"

@Composable
fun ForkContent(background: Color, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().background(background)) {
        content()
    }
}
