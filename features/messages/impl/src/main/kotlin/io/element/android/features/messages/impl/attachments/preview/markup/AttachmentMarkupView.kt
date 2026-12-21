/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.attachments.preview.markup

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.unit.dp
import io.element.android.compound.theme.ElementTheme
import io.element.android.compound.tokens.generated.CompoundIcons
import io.element.android.features.messages.impl.R
import io.element.android.features.messages.impl.attachments.preview.animateEditorChrome
import io.element.android.features.messages.impl.attachments.preview.sharedEditorImage
import io.element.android.libraries.designsystem.preview.ElementPreviewDark
import io.element.android.libraries.designsystem.theme.components.ButtonSize
import io.element.android.libraries.designsystem.theme.components.Icon
import io.element.android.libraries.designsystem.theme.components.IconButton
import io.element.android.libraries.designsystem.theme.components.Scaffold
import io.element.android.libraries.designsystem.theme.components.TextButton
import io.element.android.libraries.designsystem.theme.components.TopAppBar
import io.element.android.libraries.markup.MarkupCanvas
import io.element.android.libraries.markup.MarkupTool
import io.element.android.libraries.ui.strings.CommonStrings

private const val DEFAULT_BRUSH_INDEX = 1

/**
 * Figma link : https://www.figma.com/design/rtkSLdRuaQaRYP6FTrtdJg/-878--Draw-on-uploaded-images?node-id=1-419&p=f&t=NOqsUGidRG9Y4Fw1-0
 */
@Composable
internal fun AttachmentMarkupView(
    state: AttachmentMarkupState,
    onCancelClick: () -> Unit,
    onDoneClick: () -> Unit,
    onPickColor: (Float) -> Unit,
    modifier: Modifier = Modifier,
    initialColorBarVisible: Boolean = false,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
) {
    val markupState = state.markupState
    var isColorBarVisible by remember { mutableStateOf(initialColorBarVisible) }
    var selectedBrushIndex by remember { mutableIntStateOf(DEFAULT_BRUSH_INDEX) }
    var colorFraction by remember { mutableFloatStateOf(state.initialColorFraction) }
    val penColor = markupColorAt(colorFraction)

    // Keyed on the state too: reopening swaps in a new one, and it starts on MarkupDefaults.Tool
    // — black — until this has run against it.
    LaunchedEffect(markupState, selectedBrushIndex, penColor) {
        val brush = MarkupBrushes[selectedBrushIndex]
        markupState.tool = brush.toolWith(penColor)
        markupState.brushWidth = brush.widthDp.dp
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            MarkupTopBar(
                canUndo = markupState.canUndo,
                penColor = penColor,
                isBlurSelected = markupState.tool is MarkupTool.Blur,
                onClearClick = markupState::clear,
                onUndoClick = markupState::undo,
                onPencilClick = { isColorBarVisible = !isColorBarVisible },
            )
        },
        bottomBar = {
            MarkupBottomBar(
                selectedBrushIndex = selectedBrushIndex,
                isDoneEnabled = state.hasChanges,
                onSelectBrush = { selectedBrushIndex = it },
                onCancelClick = onCancelClick,
                onDoneClick = onDoneClick,
                modifier = Modifier
                    .animateEditorChrome(animatedVisibilityScope)
                    .navigationBarsPadding()
                    .fillMaxWidth()
                    .padding(16.dp)
            )
        },
        contentWindowInsets = WindowInsets(0),
    ) { paddingValues ->
        // The canvas gets the space between the bars, so no part of the image hides behind them.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .sharedEditorImage(sharedTransitionScope, animatedVisibilityScope)
        ) {
            MarkupCanvas(
                image = state.image,
                state = markupState,
                contentDescription = stringResource(CommonStrings.common_image),
                modifier = Modifier.fillMaxSize(),
            )
            if (isColorBarVisible && markupState.tool !is MarkupTool.Blur) {
                MarkupColorBar(
                    fraction = colorFraction,
                    onFractionChange = { colorFraction = it },
                    onFractionCommit = onPickColor,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 10.dp, end = ColorBarEndPadding),
                )
            }
        }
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
    TopAppBar(
        title = {},
        modifier = modifier,
        navigationIcon = {
            TextButton(
                text = stringResource(CommonStrings.action_clear),
                size = ButtonSize.Medium,
                enabled = canUndo,
                destructive = canUndo,
                onClick = onClearClick,
            )
        },
        actions = {
            IconButton(
                onClick = onUndoClick,
                enabled = canUndo,
            ) {
                Icon(
                    imageVector = CompoundIcons.Reply(),
                    contentDescription = stringResource(CommonStrings.action_undo),
                )
            }
            IconButton(onClick = onPencilClick) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(if (isBlurSelected) ElementTheme.colors.bgSubtlePrimary else penColor),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = CompoundIcons.EditSolid(),
                        contentDescription = stringResource(R.string.screen_media_upload_preview_a11y_markup_color),
                        tint = ElementTheme.colors.iconPrimary,
                    )
                }
            }
        },
    )
}

@Preview
@Composable
internal fun AttachmentMarkupViewPreview(
    @PreviewParameter(AttachmentMarkupStatePreviewParam::class) state: AttachmentMarkupState,
) = ElementPreviewDark {
    AttachmentMarkupView(
        state = state,
        onCancelClick = {},
        onDoneClick = {},
        onPickColor = {},
        initialColorBarVisible = state.markupState.strokes.isNotEmpty(),
    )
}
