/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.attachments.preview

import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.IntSize
import io.element.android.features.messages.impl.attachments.preview.imageeditor.AttachmentImageEditorState
import io.element.android.features.messages.impl.attachments.preview.markup.AttachmentMarkupState

enum class EditorKind { Crop, Markup }

@Immutable
sealed interface EditorSession {
    val index: Int

    data class Crop(
        override val index: Int,
        val state: AttachmentImageEditorState,
    ) : EditorSession

    data class Markup(
        override val index: Int,
        val state: AttachmentMarkupState,
        /** Captured when the session opened: `✓` maps the strokes back through this same size. */
        val sourceSize: IntSize,
    ) : EditorSession
}
