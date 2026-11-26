/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.attachments.preview.markup

import androidx.compose.runtime.Immutable
import io.element.android.libraries.markup.MarkupState
import io.element.android.libraries.markup.MarkupStroke
import io.element.android.libraries.mediaviewer.api.local.LocalMedia

/**
 * [localMedia] is the *edited* media, which is what the user sees and draws on; [markupState]
 * holds the strokes in that image's coordinates until `✓` maps them back to the original.
 */
@Immutable
data class AttachmentMarkupState(
    val localMedia: LocalMedia,
    val markupState: MarkupState,
    /** What the screen opened with, so clearing restored strokes still counts as a change. */
    val initialStrokes: List<MarkupStroke>,
) {
    val hasChanges: Boolean get() = markupState.strokes != initialStrokes
}
