/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.architecture.nav3

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.scene.OverlayScene
import androidx.navigation3.scene.Scene
import androidx.navigation3.scene.SceneStrategy
import androidx.navigation3.scene.SceneStrategyScope
import kotlinx.coroutines.flow.first

/**
 * How an [Overlay] appears and disappears. [None] shows and hides it immediately.
 */
@Immutable
data class OverlayTransition(
    val enter: EnterTransition = fadeIn(),
    val exit: ExitTransition = fadeOut(),
) {
    companion object {
        val Default = OverlayTransition()
        val None = OverlayTransition(enter = EnterTransition.None, exit = ExitTransition.None)
    }
}

/**
 * Displays the last entry full screen on top of the previous ones when it's marked with [overlay] metadata.
 *
 * Being an [OverlayScene], the entries below keep being rendered (capped at STARTED by `NavDisplay`), and
 * back is handled by `NavDisplay`, including predictive back.
 */
internal class FullScreenOverlaySceneStrategy<T : Any>(
    private val transition: OverlayTransition,
) : SceneStrategy<T> {
    override fun SceneStrategyScope<T>.calculateScene(entries: List<NavEntry<T>>): Scene<T>? {
        val lastEntry = entries.lastOrNull() ?: return null
        if (lastEntry.metadata[OVERLAY_KEY] != true) return null
        val previousEntries = entries.dropLast(1)
        // An OverlayScene needs something below it
        if (previousEntries.isEmpty()) return null
        return FullScreenOverlayScene(
            key = lastEntry.contentKey,
            entry = lastEntry,
            previousEntries = previousEntries,
            overlaidEntries = previousEntries,
            transition = transition,
        )
    }

    companion object {
        private const val OVERLAY_KEY = "io.element.android.libraries.architecture.nav3.overlay"

        /** Metadata to add to a [NavEntry] so it's displayed as a full screen overlay. */
        fun overlay(): Map<String, Any> = mapOf(OVERLAY_KEY to true)
    }
}

private class FullScreenOverlayScene<T : Any>(
    override val key: Any,
    private val entry: NavEntry<T>,
    override val previousEntries: List<NavEntry<T>>,
    override val overlaidEntries: List<NavEntry<T>>,
    private val transition: OverlayTransition,
) : OverlayScene<T> {
    // NavDisplay keeps the first instance created for a given key, so this state survives scene recalculations.
    private val visibleState = MutableTransitionState(false).apply { targetState = true }

    override val entries: List<NavEntry<T>> = listOf(entry)

    override val content: @Composable () -> Unit = {
        AnimatedVisibility(
            visibleState = visibleState,
            enter = transition.enter,
            exit = transition.exit,
            modifier = Modifier.fillMaxSize(),
        ) {
            entry.Content()
        }
    }

    override suspend fun onRemove() {
        visibleState.targetState = false
        snapshotFlow { visibleState.isIdle && !visibleState.currentState }.first { it }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is FullScreenOverlayScene<*>) return false
        return key == other.key && entry == other.entry && previousEntries == other.previousEntries
    }

    override fun hashCode(): Int {
        var result = key.hashCode()
        result = 31 * result + entry.hashCode()
        result = 31 * result + previousEntries.hashCode()
        return result
    }
}
