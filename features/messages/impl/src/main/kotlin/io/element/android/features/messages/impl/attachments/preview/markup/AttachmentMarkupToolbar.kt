/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.attachments.preview.markup

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp
import io.element.android.compound.theme.ElementTheme
import io.element.android.compound.tokens.generated.CompoundIcons
import io.element.android.features.messages.impl.R
import io.element.android.libraries.designsystem.theme.components.Icon
import io.element.android.libraries.markup.MarkupTool
import io.element.android.libraries.ui.strings.CommonStrings

private val ColorBarWidth = 16.dp
private val ColorBarHeight = 241.dp
private val ColorBarThumbWidth = 33.dp
private val ColorBarThumbHeight = 8.dp
private val ButtonSize = 36.dp
private val IconSize = 24.dp

/**
 * The gradient the thumb picks from, lifted from the Figma frame so the bar you see and the colour
 * you get are the same function.
 */
internal val MarkupColorStops = arrayOf(
    0f to Color(0xFF14171B),
    0.10096f to Color(0xFFEBEEF2),
    0.2f to Color(0xFFF6913D),
    0.3f to Color(0xFFFEDB58),
    0.4f to Color(0xFF72D5AE),
    0.5f to Color(0xFF129A78),
    0.6f to Color(0xFF7AACF4),
    0.7f to Color(0xFF0B49AB),
    0.8f to Color(0xFF5A27C6),
    1f to Color(0xFFFD3E3C),
)

internal fun markupColorAt(fraction: Float): Color {
    val clamped = fraction.coerceIn(0f, 1f)
    val upperIndex = MarkupColorStops.indexOfFirst { it.first >= clamped }.coerceAtLeast(1)
    val (lowerStop, lowerColor) = MarkupColorStops[upperIndex - 1]
    val (upperStop, upperColor) = MarkupColorStops[upperIndex]
    val span = upperStop - lowerStop
    return if (span <= 0f) upperColor else lerp(lowerColor, upperColor, (clamped - lowerStop) / span)
}

/** Vertical colour picker, shown only once the pencil asks for it. */
@Composable
internal fun MarkupColorBar(
    fraction: Float,
    onFractionChange: (Float) -> Unit,
    onFractionCommit: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val description = stringResource(R.string.a11y_markup_color)

    fun select(y: Float, heightPx: Float): Float {
        val next = (y / heightPx).coerceIn(0f, 1f)
        onFractionChange(next)
        return next
    }

    Box(
        modifier = modifier
            .width(ColorBarThumbWidth)
            .height(ColorBarHeight)
            // progressBarRangeInfo + setProgress is what makes TalkBack treat this as adjustable.
            .semantics {
                contentDescription = description
                progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
                setProgress { target ->
                    val next = target.coerceIn(0f, 1f)
                    onFractionChange(next)
                    onFractionCommit(next)
                    true
                }
            }
            .pointerInput(Unit) {
                detectTapGestures { onFractionCommit(select(it.y, size.height.toFloat())) }
            }
            .pointerInput(Unit) {
                // Live while dragging, reported once at the end: the committed value outlives the
                // screen, and a presenter event per sample would be a recomposition per sample.
                var latest = fraction
                detectDragGestures(
                    onDragStart = { latest = select(it.y, size.height.toFloat()) },
                    onDragEnd = { onFractionCommit(latest) },
                ) { change, _ ->
                    latest = select(change.position.y, size.height.toFloat())
                    change.consume()
                }
            },
        contentAlignment = Alignment.TopCenter,
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .width(ColorBarWidth)
                .fillMaxHeight()
                .clip(RoundedCornerShape(20.dp))
                .background(Brush.verticalGradient(colorStops = MarkupColorStops))
                .border(2.dp, ElementTheme.colors.iconPrimary, RoundedCornerShape(20.dp))
        )
        Box(
            modifier = Modifier
                .offset {
                    val travel = ColorBarHeight.toPx() - ColorBarThumbHeight.toPx()
                    androidx.compose.ui.unit.IntOffset(x = 0, y = (travel * fraction).toInt())
                }
                .size(width = ColorBarThumbWidth, height = ColorBarThumbHeight)
                .clip(RoundedCornerShape(8.dp))
                .background(ElementTheme.colors.iconPrimary)
        )
    }
}

internal data class MarkupBrush(
    val isBlur: Boolean,
    val widthDp: Int,
    @DrawableRes val icon: Int,
    @StringRes val description: Int,
) {
    fun toolWith(penColor: Color): MarkupTool = if (isBlur) MarkupTool.Blur else MarkupTool.Pen(penColor)
}

/** Thin / regular / thick pen, then blur — the four presets the design offers. */
internal val MarkupBrushes = listOf(
    MarkupBrush(isBlur = false, widthDp = 4, R.drawable.ic_markup_draw_thin, R.string.a11y_markup_pen_thin),
    MarkupBrush(isBlur = false, widthDp = 16, R.drawable.ic_markup_draw_medium, R.string.a11y_markup_pen_regular),
    MarkupBrush(isBlur = false, widthDp = 40, R.drawable.ic_markup_draw_thick, R.string.a11y_markup_pen_thick),
    // A hairline blur redacts nothing, so blur keeps the thick width whatever the pen was set to.
    MarkupBrush(isBlur = true, widthDp = 40, R.drawable.ic_markup_blur, R.string.a11y_markup_blur),
)

@Composable
internal fun MarkupBottomBar(
    selectedBrushIndex: Int,
    isDoneEnabled: Boolean,
    onBrushSelected: (Int) -> Unit,
    onCancelClick: () -> Unit,
    onDoneClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .background(ElementTheme.colors.bgCanvasDefault)
            // The design's 32dp bottom padding covers the home indicator, which the inset adds.
            .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MarkupIconButton(
            onClick = onCancelClick,
            enabled = true,
            contentDescription = stringResource(CommonStrings.action_cancel),
        ) {
            Icon(
                imageVector = CompoundIcons.Close(),
                contentDescription = null,
                tint = ElementTheme.colors.iconPrimary,
                modifier = Modifier.size(IconSize),
            )
        }
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(99.dp))
                .background(ElementTheme.colors.bgSubtlePrimary)
                .padding(6.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MarkupBrushes.forEachIndexed { index, brush ->
                val selected = index == selectedBrushIndex
                Box(
                    modifier = Modifier
                        .size(ButtonSize)
                        .clip(CircleShape)
                        .background(if (selected) ElementTheme.colors.bgActionPrimaryRest else Color.Transparent)
                        .selectable(selected = selected, onClick = { onBrushSelected(index) }),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(brush.icon),
                        contentDescription = stringResource(brush.description),
                        tint = if (selected) ElementTheme.colors.iconOnSolidPrimary else ElementTheme.colors.iconPrimary,
                        modifier = Modifier.size(IconSize),
                    )
                }
            }
        }
        MarkupIconButton(
            onClick = onDoneClick,
            enabled = isDoneEnabled,
            contentDescription = stringResource(CommonStrings.action_done),
        ) {
            Icon(
                imageVector = CompoundIcons.Check(),
                contentDescription = null,
                tint = if (isDoneEnabled) ElementTheme.colors.iconPrimary else ElementTheme.colors.iconDisabled,
                modifier = Modifier.size(IconSize),
            )
        }
    }
}

@Composable
private fun MarkupIconButton(
    onClick: () -> Unit,
    enabled: Boolean,
    contentDescription: String,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(ButtonSize)
            .clip(CircleShape)
            .selectable(
                selected = false,
                enabled = enabled,
                onClick = onClick,
            )
            .semantics {
                this.contentDescription = contentDescription
                role = Role.Button
            },
        contentAlignment = Alignment.Center,
        content = { content() },
    )
}
