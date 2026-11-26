/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.attachments.preview.markup

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import io.element.android.compound.theme.ElementTheme
import io.element.android.compound.tokens.generated.CompoundIcons
import io.element.android.features.messages.impl.R
import io.element.android.libraries.designsystem.theme.components.Icon
import io.element.android.libraries.designsystem.theme.components.Text
import io.element.android.libraries.markup.MarkupCanvas
import io.element.android.libraries.markup.MarkupTool
import io.element.android.libraries.ui.strings.CommonStrings

/** The canvas never needs the full-resolution bitmap: strokes are normalized before they're stored. */
private const val MARKUP_MAX_DECODE_PX = 2048

private const val DEFAULT_BRUSH_INDEX = 1

@Composable
internal fun AttachmentMarkupView(
    state: AttachmentMarkupState,
    onCancelClick: () -> Unit,
    onDoneClick: () -> Unit,
    modifier: Modifier = Modifier,
    initialColorBarVisible: Boolean = false,
) {
    val markupState = state.markupState
    var isColorBarVisible by remember { mutableStateOf(initialColorBarVisible) }
    var selectedBrushIndex by remember { mutableIntStateOf(DEFAULT_BRUSH_INDEX) }
    var penColor by remember { mutableStateOf(markupColorAt(1f)) }
    val image = rememberMarkupImage(state.localMedia.uri)

    LaunchedEffect(selectedBrushIndex, penColor) {
        val brush = MarkupBrushes[selectedBrushIndex]
        markupState.tool = brush.toolWith(penColor)
        markupState.brushWidth = brush.widthDp.dp
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ElementTheme.colors.bgCanvasDefault)
            .statusBarsPadding()
    ) {
        MarkupTopBar(
            canUndo = markupState.canUndo,
            penColor = penColor,
            isBlurSelected = markupState.tool is MarkupTool.Blur,
            onClearClick = markupState::clear,
            onUndoClick = markupState::undo,
            onPencilClick = { isColorBarVisible = !isColorBarVisible },
            modifier = Modifier.fillMaxWidth(),
        )
        // The canvas gets the space between the bars, so no part of the image hides behind them.
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (image != null) {
                MarkupCanvas(
                    image = image,
                    state = markupState,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (isColorBarVisible && markupState.tool !is MarkupTool.Blur) {
                MarkupColorBar(
                    onColorSelected = { penColor = it },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 10.dp, end = 18.dp),
                )
            }
        }
        MarkupBottomBar(
            selectedBrushIndex = selectedBrushIndex,
            isDoneEnabled = state.hasChanges,
            onBrushSelected = { selectedBrushIndex = it },
            onCancelClick = onCancelClick,
            onDoneClick = onDoneClick,
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding(),
        )
    }
}

@Composable
private fun MarkupTopBar(
    canUndo: Boolean,
    penColor: Color,
    isBlurSelected: Boolean,
    onClearClick: () -> Unit,
    onUndoClick: () -> Unit,
    onPencilClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .background(ElementTheme.colors.bgCanvasDefault)
            .height(64.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(CommonStrings.action_clear),
            style = ElementTheme.typography.fontBodyLgMedium,
            color = if (canUndo) ElementTheme.colors.textCriticalPrimary else ElementTheme.colors.textDisabled,
            modifier = Modifier.clickable(enabled = canUndo, onClick = onClearClick),
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = CompoundIcons.Reply(),
                contentDescription = stringResource(R.string.action_undo),
                tint = if (canUndo) ElementTheme.colors.iconPrimary else ElementTheme.colors.iconDisabled,
                modifier = Modifier
                    .size(24.dp)
                    .clickable(enabled = canUndo, onClick = onUndoClick),
            )
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(if (isBlurSelected) ElementTheme.colors.bgSubtlePrimary else penColor)
                    .clickable(onClick = onPencilClick),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = CompoundIcons.EditSolid(),
                    contentDescription = stringResource(R.string.a11y_markup_color),
                    tint = if (isBlurSelected) ElementTheme.colors.iconPrimary else ElementTheme.colors.iconOnSolidPrimary,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
    }
}

/**
 * A screen-sized decode is enough to draw on, and avoids holding a full-resolution bitmap for the
 * whole markup session. Hardware bitmaps are refused: the blur reads pixels back.
 */
@Composable
private fun rememberMarkupImage(uri: Uri): ImageBitmap? {
    if (LocalInspectionMode.current) {
        return remember { previewMarkupImage() }
    }
    val context = LocalContext.current
    var image by remember(uri) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(uri) {
        val request = ImageRequest.Builder(context)
            .data(uri)
            .size(MARKUP_MAX_DECODE_PX, MARKUP_MAX_DECODE_PX)
            .allowHardware(false)
            .build()
        image = context.imageLoader.execute(request).image?.toBitmap()?.asImageBitmap()
    }
    return image
}
