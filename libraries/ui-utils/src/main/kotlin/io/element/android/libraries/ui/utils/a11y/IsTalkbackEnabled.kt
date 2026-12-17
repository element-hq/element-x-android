/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.ui.utils.a11y

import android.view.accessibility.AccessibilityManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext

/**
 * The Talkback state shared with the subtree, or null when nobody provided one.
 *
 * Provide it from [rememberIsTalkbackActive] above any screen that queries [isTalkbackActive] from inside a lazy layout: without it, every
 * visible and pre-fetched item registers its own [AccessibilityManager] listener and tears it down again on recycle.
 */
val LocalIsTalkbackActive = staticCompositionLocalOf<Boolean?> { null }

/**
 * Whether Talkback (touch exploration) is currently enabled.
 *
 * Reads the value shared through [LocalIsTalkbackActive], and falls back to observing the [AccessibilityManager] directly when there is none.
 */
@Composable
fun isTalkbackActive(): Boolean {
    return LocalIsTalkbackActive.current ?: rememberIsTalkbackActive()
}

/**
 * Observes the Talkback state for as long as the caller stays in composition. Call this once per screen and share the result through
 * [LocalIsTalkbackActive] rather than letting each item observe on its own.
 */
@Composable
fun rememberIsTalkbackActive(): Boolean {
    val context = LocalContext.current
    val accessibilityManager = remember { context.getSystemService(AccessibilityManager::class.java) }
    var isTouchExplorationEnabled by remember { mutableStateOf(accessibilityManager.isTouchExplorationEnabled) }
    DisposableEffect(Unit) {
        val listener = AccessibilityManager.TouchExplorationStateChangeListener { enabled ->
            isTouchExplorationEnabled = enabled
        }
        accessibilityManager.addTouchExplorationStateChangeListener(listener)
        onDispose {
            accessibilityManager.removeTouchExplorationStateChangeListener(listener)
        }
    }
    return isTouchExplorationEnabled
}
