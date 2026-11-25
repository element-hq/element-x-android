/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.markup

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

/** The stroke list is the state, not a cache of it, so undo is just a list operation. */
@Stable
class MarkupState internal constructor(
    val imageSize: IntSize,
) {
    internal var strokes by mutableStateOf<List<MarkupStroke>>(emptyList())
        private set

    var tool: MarkupTool by mutableStateOf(MarkupDefaults.Tool)
    var brushWidth: Dp by mutableStateOf(MarkupDefaults.BrushWidth)

    val canUndo: Boolean get() = strokes.isNotEmpty()

    internal fun commit(stroke: MarkupStroke) {
        strokes = strokes + stroke
    }

    fun undo() {
        strokes = strokes.dropLast(1)
    }

    fun clear() {
        strokes = emptyList()
    }
}

@Composable
fun rememberMarkupState(image: ImageBitmap): MarkupState = remember(image) {
    MarkupState(IntSize(image.width, image.height))
}

object MarkupDefaults {
    val Tool: MarkupTool = MarkupTool.Pen(Color.Black)
    val BrushWidth = 16.dp
    val BrushWidths = listOf(4.dp, BrushWidth, 40.dp)

    val BrushColors = listOf(
        Color(0xFFFF3B30),
        Color(0xFFFFCC00),
        Color(0xFF34C759),
        Color(0xFF0A84FF),
        Color(0xFF000000),
        Color(0xFFFFFFFF),
    )
}
