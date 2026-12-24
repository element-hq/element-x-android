/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.attachments.preview

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.element.android.features.messages.impl.attachments.preview.imageeditor.AttachmentImageEditor
import io.element.android.features.messages.impl.attachments.preview.imageeditor.AttachmentImageEditorState
import io.element.android.features.messages.impl.attachments.preview.imageeditor.AttachmentImageEdits
import io.element.android.features.messages.impl.attachments.preview.markup.AttachmentMarkupState
import io.element.android.features.messages.impl.attachments.preview.markup.StrokeGeometry
import io.element.android.libraries.markup.MarkupState
import io.element.android.libraries.mediaviewer.api.local.LocalMedia

/** Owns the open editor, which is built whole before it goes on screen. */
@Stable
class EditorSessionHolder {
    var session by mutableStateOf<EditorSession?>(null)
        private set

    /** Returns false when one is already open, so a second tap cannot replace it. */
    fun open(session: EditorSession): Boolean {
        if (this.session != null) return false
        this.session = session
        return true
    }

    fun close() {
        session = null
    }

    /** Applies [transform] to the open crop session's edits, if a crop is what is open. */
    fun editCrop(transform: (AttachmentImageEdits) -> AttachmentImageEdits) {
        val crop = session as? EditorSession.Crop ?: return
        session = crop.copy(state = crop.state.copy(edits = transform(crop.state.edits)))
    }
}

/**
 * Everything an editor needs, resolved before it opens: the screen must not change shape once it is
 * up, or the shared element has nothing stable to animate into. Null when it cannot be opened.
 */
internal suspend fun AttachmentImageEditor.editorSessionFor(
    kind: EditorKind,
    index: Int,
    media: LocalMedia,
    edits: AttachmentImageEdits,
    markupColorFraction: Float,
): EditorSession? {
    val size = normalizedSize(media)
    return when (kind) {
        EditorKind.Crop -> EditorSession.Crop(
            index = index,
            state = AttachmentImageEditorState(
                localMedia = media,
                edits = edits,
                imageSize = size,
                // Only pay for a decode when there is ink to draw over the photo.
                image = if (edits.strokes.isEmpty()) null else renderOriginal(media),
                previewDebug = false,
            ),
        )
        EditorKind.Markup -> {
            // Without a size `✓` would have nothing to map the strokes back through.
            if (size == null) return null
            // Deliberately not the exported file: that one has the strokes burned in, and drawing
            // them again on top would leave undo and clear with nothing to remove.
            val image = renderForMarkup(media, edits) ?: return null
            val restored = StrokeGeometry.of(edits, size).toDisplay(edits.strokes)
            EditorSession.Markup(
                index = index,
                state = AttachmentMarkupState(
                    image = image,
                    markupState = MarkupState(initialStrokes = restored, initialIsDrawing = false),
                    initialStrokes = restored,
                    initialColorFraction = markupColorFraction,
                ),
                sourceSize = size,
            )
        }
    }
}
