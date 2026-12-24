/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.attachments.preview

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Shared by the crop and markup screens so their controls sit at the same height. */
internal val MediaEditorBottomBarHeight = 48.dp

private const val EDITOR_TRANSITION_MILLIS = 220

/** The controls only swap, so they fade with no movement of their own. */
private val EditorChromeEnter = fadeIn(tween(EDITOR_TRANSITION_MILLIS))
private val EditorChromeExit = fadeOut(tween(EDITOR_TRANSITION_MILLIS))

/** No-op outside an [AnimatedVisibility], so previews render the final state. */
internal fun Modifier.animateEditorChrome(scope: AnimatedVisibilityScope?): Modifier =
    animateEditorPart(scope, EditorChromeEnter, EditorChromeExit)

private fun Modifier.animateEditorPart(
    scope: AnimatedVisibilityScope?,
    enter: EnterTransition,
    exit: ExitTransition,
): Modifier = if (scope == null) {
    this
} else {
    with(scope) { this@animateEditorPart.animateEnterExit(enter = enter, exit = exit) }
}

/**
 * The editor's half of the shared image: it animates its bounds from wherever the preview was
 * showing the photo to wherever this screen shows it, so the resize is the real one rather than a
 * fixed scale factor. A no-op outside a transition, so previews render the final state.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun Modifier.sharedEditorImage(
    sharedTransitionScope: SharedTransitionScope?,
    animatedVisibilityScope: AnimatedVisibilityScope?,
): Modifier = if (sharedTransitionScope == null || animatedVisibilityScope == null) {
    this
} else {
    with(sharedTransitionScope) {
        this@sharedEditorImage.sharedElement(
            sharedContentState = rememberSharedContentState(key = SHARED_EDITOR_IMAGE_KEY),
            animatedVisibilityScope = animatedVisibilityScope,
        )
    }
}

/** Shared with the preview half in AttachmentsPreviewView. */
internal const val SHARED_EDITOR_IMAGE_KEY = "attachment-editor-image"
