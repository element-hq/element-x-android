/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.markup

import androidx.annotation.VisibleForTesting
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** The stroke list is the state, not a cache of it, so undo is just a list operation. */
@Stable
class MarkupState(
    initialStrokes: List<MarkupStroke> = emptyList(),
    initialIsDrawing: Boolean = false,
) {
    var strokes by mutableStateOf(initialStrokes)
        private set

    var tool: MarkupTool by mutableStateOf(MarkupDefaults.Tool)
    var brushWidth: Dp by mutableStateOf(MarkupDefaults.BrushWidth)

    /** True while a gesture is in progress, so the screen can hide its chrome. */
    var isDrawing: Boolean by mutableStateOf(initialIsDrawing)
        internal set

    val canUndo: Boolean get() = strokes.isNotEmpty()

    internal fun commit(stroke: MarkupStroke) {
        strokes = strokes + stroke
    }

    /** The canvas is the only real caller; tests need a way in without a gesture. */
    @VisibleForTesting
    fun commitForTest(stroke: MarkupStroke) = commit(stroke)

    fun undo() {
        strokes = strokes.dropLast(1)
    }

    fun clear() {
        strokes = emptyList()
    }
}

object MarkupDefaults {
    val Tool: MarkupTool = MarkupTool.Pen(Color.Black)
    val BrushWidth = 16.dp
    val BrushWidths = listOf(4.dp, BrushWidth, 40.dp)
}
