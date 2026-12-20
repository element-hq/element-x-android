/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.architecture.nav3

import android.os.Bundle
import android.os.Parcelable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavEntryDecorator
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.scene.SinglePaneSceneStrategy
import androidx.navigation3.ui.NavDisplay
import timber.log.Timber

/**
 * A [Node] that owns a [BackStack] of [NavTarget]s and renders it with a Navigation 3 [NavDisplay].
 *
 * Like Appyx's `ParentNode`, it creates its children with [resolve] (an exhaustive `when`, so a missing destination
 * is a compile error), keeps them alive while they are in the back stack, saves their state and destroys them when
 * they are popped.
 *
 * It also has an [overlay]: a single target displayed full screen on top of the back stack, like Appyx's `Overlay`.
 * Back presses and [Node.navigateUp] from a child hide the overlay first, then pop the back stack.
 */
@Stable
abstract class BaseFlowNode<NavTarget : Parcelable>(
    initialElement: NavTarget,
    buildContext: BuildContext,
    plugins: List<Plugin>,
) : Node(buildContext, plugins) {
    private val savedChildrenState: Bundle? = buildContext.savedState?.getBundle(KEY_CHILDREN)

    val backstack = BackStack(
        initialElement = initialElement,
        savedState = buildContext.savedState?.getBundle(KEY_BACKSTACK),
    )

    val overlay = Overlay<NavTarget>(
        savedState = buildContext.savedState?.getBundle(KEY_OVERLAY),
    )

    private val children = mutableMapOf<String, Node>()

    init {
        lifecycle.addObserver(
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_DESTROY) {
                    children.values.forEach { it.updateLifecycleState(Lifecycle.State.DESTROYED) }
                    children.clear()
                }
            }
        )
    }

    abstract fun resolve(navTarget: NavTarget, buildContext: BuildContext): Node

    override fun saveInstanceState(): Bundle = Bundle().apply {
        putBundle(KEY_BACKSTACK, backstack.saveInstanceState())
        putBundle(KEY_OVERLAY, overlay.saveInstanceState())
        putBundle(
            KEY_CHILDREN,
            Bundle().apply {
                (backstack.entries + listOfNotNull(overlay.entry)).forEach { entry ->
                    children[entry.id]?.let { putBundle(entry.id, it.saveInstanceState()) }
                }
            }
        )
    }

    private fun childFor(entry: BackStack.Entry<NavTarget>): Node = children.getOrPut(entry.id) {
        val childBuildContext = BuildContext(
            parent = this,
            savedState = savedChildrenState?.getBundle(entry.id),
            onNavigateUp = {
                // Same behaviour as Appyx: handle it here if possible, otherwise let our own parent handle it
                if (!handleBack()) navigateUp()
            },
            appyxHost = appyxHost,
        )
        resolve(entry.target, childBuildContext).apply {
            updateLifecycleState(Lifecycle.State.CREATED)
        }
    }

    /**
     * Hide the overlay if it's shown, otherwise pop the back stack.
     * @return false if there was nothing to do, i.e. the back stack only has its root and no overlay is shown.
     */
    private fun handleBack(): Boolean = overlay.hide() || backstack.pop()

    private fun destroyChild(id: String) {
        Timber.v("Destroying child $id of ${this::class.java.simpleName}")
        children.remove(id)?.updateLifecycleState(Lifecycle.State.DESTROYED)
    }

    /**
     * Render the back stack and, on top of it, the [overlay] if it's shown.
     *
     * @param modifier the modifier to apply to the [NavDisplay].
     * @param overlayTransition how the overlay appears and disappears.
     */
    @Composable
    fun BackstackView(
        modifier: Modifier = Modifier,
        overlayTransition: OverlayTransition = OverlayTransition.Default,
    ) {
        val nodeDecorator = remember {
            // onPop is called once the entry has left the back stack *and* the composition (after the exit animation)
            NavEntryDecorator<BackStack.Entry<NavTarget>>(onPop = { contentKey -> destroyChild(contentKey as String) }) { entry ->
                entry.Content()
            }
        }
        // The overlay is shown in the same NavDisplay as the last entry, so NavDisplay handles back, lifecycle and saved state for it
        val overlayEntry = overlay.entry
        val displayedEntries = remember(backstack.entries.toList(), overlayEntry) {
            backstack.entries + listOfNotNull(overlayEntry)
        }
        val sceneStrategies = remember(overlayTransition) {
            listOf(FullScreenOverlaySceneStrategy<BackStack.Entry<NavTarget>>(overlayTransition), SinglePaneSceneStrategy())
        }
        NavDisplay(
            backStack = displayedEntries,
            modifier = modifier,
            onBack = { handleBack() },
            entryDecorators = listOf(
                rememberSaveableStateHolderNavEntryDecorator(),
                nodeDecorator,
            ),
            sceneStrategies = sceneStrategies,
            entryProvider = { entry ->
                NavEntry(
                    key = entry,
                    contentKey = entry.id,
                    metadata = if (entry == overlayEntry) FullScreenOverlaySceneStrategy.overlay() else emptyMap(),
                ) {
                    ChildView(childFor(entry))
                }
            },
        )
    }

    /**
     * Render [child], making its lifecycle follow the one Navigation 3 gives to its entry
     * (RESUMED when on top of the back stack, CREATED when popped and animating out, capped by this node's lifecycle).
     */
    @Composable
    private fun ChildView(child: Node) {
        val entryLifecycle = LocalLifecycleOwner.current.lifecycle
        DisposableEffect(child, entryLifecycle) {
            val observer = LifecycleEventObserver { _, _ ->
                child.updateLifecycleState(entryLifecycle.currentState.coerceAtLeast(Lifecycle.State.CREATED))
            }
            entryLifecycle.addObserver(observer)
            onDispose {
                entryLifecycle.removeObserver(observer)
                child.updateLifecycleState(Lifecycle.State.CREATED)
            }
        }
        CompositionLocalProvider(LocalLifecycleOwner provides child) {
            child.View(Modifier)
        }
    }

    private companion object {
        const val KEY_BACKSTACK = "nav3.backstack"
        const val KEY_CHILDREN = "nav3.children"
        const val KEY_OVERLAY = "nav3.overlay"
    }
}
