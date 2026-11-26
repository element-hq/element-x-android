/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.attachments.preview.markup

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.IconButtonDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.element.android.compound.theme.ElementTheme
import io.element.android.compound.tokens.generated.CompoundIcons
import io.element.android.features.messages.impl.R
import io.element.android.libraries.designsystem.theme.components.Icon
import io.element.android.libraries.designsystem.theme.components.IconButton
import io.element.android.libraries.designsystem.theme.components.Scaffold
import io.element.android.libraries.designsystem.theme.components.Text
import io.element.android.libraries.designsystem.theme.components.TopAppBar
import io.element.android.libraries.markup.MarkupCanvas
import io.element.android.libraries.markup.MarkupTool
import io.element.android.libraries.ui.strings.CommonStrings

private const val DEFAULT_BRUSH_INDEX = 1

@Composable
internal fun AttachmentMarkupView(
    state: AttachmentMarkupState,
    onCancelClick: () -> Unit,
    onDoneClick: () -> Unit,
    onColorPicked: (Float) -> Unit,
    modifier: Modifier = Modifier,
    initialColorBarVisible: Boolean = false,
) {
    val markupState = state.markupState
    var isColorBarVisible by remember { mutableStateOf(initialColorBarVisible) }
    var selectedBrushIndex by remember { mutableIntStateOf(DEFAULT_BRUSH_INDEX) }
    // Live while the bar is dragged; the presenter is told once per gesture so it survives the screen.
    var colorFraction by remember { mutableFloatStateOf(state.initialColorFraction) }
    val penColor = markupColorAt(colorFraction)

    LaunchedEffect(selectedBrushIndex, penColor) {
        val brush = MarkupBrushes[selectedBrushIndex]
        markupState.tool = brush.toolWith(penColor)
        markupState.brushWidth = brush.widthDp.dp
    }

    // Same structure as the crop editor, so both screens put their bars in the same place:
    // the bars own their window insets, the content owns none.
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
                onBrushSelected = { selectedBrushIndex = it },
                onCancelClick = onCancelClick,
                onDoneClick = onDoneClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding(),
            )
        },
        contentWindowInsets = WindowInsets(0),
    ) { paddingValues ->
        // The canvas gets the space between the bars, so no part of the image hides behind them.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            if (state.image != null) {
                MarkupCanvas(
                    image = state.image,
                    state = markupState,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (isColorBarVisible && markupState.tool !is MarkupTool.Blur) {
                MarkupColorBar(
                    fraction = colorFraction,
                    onFractionChange = { colorFraction = it },
                    onFractionCommit = onColorPicked,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 10.dp, end = 18.dp),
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
        modifier = modifier,
        title = {
            Text(
                text = stringResource(CommonStrings.action_clear),
                style = ElementTheme.typography.fontBodyLgMedium,
                color = if (canUndo) ElementTheme.colors.textCriticalPrimary else ElementTheme.colors.textDisabled,
                modifier = Modifier.clickable(enabled = canUndo, onClick = onClearClick),
            )
        },
        actions = {
            IconButton(
                onClick = onUndoClick,
                enabled = canUndo,
            ) {
                Icon(
                    imageVector = CompoundIcons.Reply(),
                    contentDescription = stringResource(R.string.action_undo),
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            IconButton(
                onClick = onPencilClick,
                modifier = Modifier.size(PencilButtonSize),
                colors = IconButtonDefaults.iconButtonColors(
                    // The pencil wears the colour it will draw with, and goes neutral for blur.
                    containerColor = if (isBlurSelected) ElementTheme.colors.bgSubtlePrimary else penColor,
                    contentColor = ElementTheme.colors.iconPrimary,
                ),
            ) {
                Icon(
                    imageVector = CompoundIcons.EditSolid(),
                    contentDescription = stringResource(R.string.a11y_markup_color),
                )
            }
        },
    )
}

private val PencilButtonSize = 36.dp
