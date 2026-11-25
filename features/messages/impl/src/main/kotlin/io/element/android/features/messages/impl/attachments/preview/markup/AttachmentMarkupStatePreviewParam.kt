/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.attachments.preview.markup

import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import androidx.compose.ui.unit.IntSize
import androidx.core.net.toUri
import io.element.android.libraries.designsystem.preview.ElementPreview
import io.element.android.libraries.designsystem.preview.PreviewsDayNight
import io.element.android.libraries.markup.MarkupState
import io.element.android.libraries.markup.MarkupStroke
import io.element.android.libraries.markup.MarkupTool
import io.element.android.libraries.mediaviewer.api.MediaInfo
import io.element.android.libraries.mediaviewer.api.anImageMediaInfo
import io.element.android.libraries.mediaviewer.api.local.LocalMedia
import kotlin.math.max
import kotlin.math.sin

private val PreviewImageSize = IntSize(width = 1200, height = 900)

/** A generated bitmap keeps preview screenshots deterministic and asset-free. */
internal fun previewMarkupImage(): ImageBitmap =
    ImageBitmap(PreviewImageSize.width, PreviewImageSize.height, ImageBitmapConfig.Argb8888).also { bitmap ->
        Canvas(bitmap).drawRect(
            left = 0f,
            top = 0f,
            right = PreviewImageSize.width.toFloat(),
            bottom = PreviewImageSize.height.toFloat(),
            paint = Paint().apply { color = Color(0xFF5A6472) },
        )
    }

open class AttachmentMarkupStatePreviewParam : PreviewParameterProvider<AttachmentMarkupState> {
    override val values = sequenceOf(
        anAttachmentMarkupState(),
        anAttachmentMarkupState(strokes = previewStrokes(blur = false)),
        anAttachmentMarkupState(strokes = previewStrokes(blur = true)),
        anAttachmentMarkupState(strokes = previewStrokes(blur = false)),
        anAttachmentMarkupState(strokes = previewStrokes(blur = false), isDrawing = true),
    )
}

fun anAttachmentMarkupState(
    mediaInfo: MediaInfo = anImageMediaInfo(),
    strokes: List<MarkupStroke> = emptyList(),
    isDrawing: Boolean = false,
) = AttachmentMarkupState(
    localMedia = LocalMedia("file://path".toUri(), mediaInfo),
    markupState = MarkupState(initialStrokes = strokes, initialIsDrawing = isDrawing),
)

private fun previewStrokes(blur: Boolean): List<MarkupStroke> = (0 until 3).map { index ->
    MarkupStroke(
        points = previewPoints(index),
        tool = if (blur) MarkupTool.Blur else MarkupTool.Pen(markupColorAt(index / 3f)),
        width = if (blur) 0.04f else 0.01f,
    )
}

/** Deterministic, so preview screenshots stay stable across runs. Normalized to the long side. */
private fun previewPoints(index: Int): List<Offset> {
    val longestSide = max(PreviewImageSize.width, PreviewImageSize.height).toFloat()
    val baseline = PreviewImageSize.height * (index + 1) / 6f
    return (0..40).map { step ->
        val x = step * PreviewImageSize.width / 40f
        Offset(x = x / longestSide, y = (baseline + sin(step / 4f + index) * 40f) / longestSide)
    }
}

@PreviewsDayNight
@Composable
internal fun AttachmentMarkupViewPreview(
    @PreviewParameter(AttachmentMarkupStatePreviewParam::class) state: AttachmentMarkupState,
) = ElementPreview {
    AttachmentMarkupView(
        state = state,
        onCancelClick = {},
        onDoneClick = {},
        initialColorBarVisible = state.markupState.strokes.isNotEmpty(),
    )
}
