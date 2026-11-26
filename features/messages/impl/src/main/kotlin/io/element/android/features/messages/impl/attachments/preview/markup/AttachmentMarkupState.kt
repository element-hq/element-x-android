/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.attachments.preview.markup

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.ImageBitmap
import io.element.android.libraries.markup.MarkupState
import io.element.android.libraries.markup.MarkupStroke

/**
 * [image] is the photo as currently framed and *without* strokes — they are drawn on top as
 * editable vectors, so undo and clear can reach the ones an earlier visit committed. [markupState]
 * holds them in that image's coordinates until `✓` maps them back to the original.
 */
@Immutable
data class AttachmentMarkupState(
    val image: ImageBitmap?,
    val markupState: MarkupState,
    /** What the screen opened with, so clearing restored strokes still counts as a change. */
    val initialStrokes: List<MarkupStroke>,
    /** Where the colour bar's thumb sat last time, so it resumes instead of snapping back to red. */
    val initialColorFraction: Float,
) {
    val hasChanges: Boolean get() = markupState.strokes != initialStrokes
}
