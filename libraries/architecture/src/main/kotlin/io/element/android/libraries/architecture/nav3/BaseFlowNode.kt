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
import androidx.lifecycle.lifecycleScope
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.scene.SinglePaneSceneStrategy
import androidx.navigation3.ui.NavDisplay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber
import kotlin.reflect.KClass
import kotlin.reflect.safeCast

/**
 * A [Node] that owns a [BackStack] of [NavTarget]s and renders it with a Navigation 3 [NavDisplay].
 *
 * Like Appyx's `ParentNode`, it creates its children with [resolve] (an exhaustive `when`, so a missing destination
 * is a compile error), keeps them alive while they are in the back stack, saves their state and destroys them when
 * they are popped.
 *
 * Children are created as soon as their target is added (once this node is created), not when they are displayed,
 * so navigation also works while the app is in background, e.g. when handling a deep link. They are exposed in
 * [children], and [attachChild], [waitForChildAttached], [waitForNavTargetAttached], [whenChildAttached] and
 * [whenChildrenAttached] work like the Appyx ones.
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

    /** A child node, with the target it was created for. */
    data class Child<T : Parcelable>(
        val navTarget: T,
        val node: Node,
    )

    private val childrenById = mutableMapOf<String, Node>()
    private val composedChildIds = mutableSetOf<String>()
    private val mutableChildren = MutableStateFlow<List<Child<NavTarget>>>(emptyList())
    private val childCallbacks = mutableListOf<ChildCallback<NavTarget>>()
    private var isSyncingChildren = false
    private var isSyncChildrenPending = false

    /**
     * The children of the entries currently in the back stack, then the overlay's one, in this order.
     */
    val children: StateFlow<List<Child<NavTarget>>> = mutableChildren.asStateFlow()

    init {
        backstack.onChange = ::syncChildren
        overlay.onChange = ::syncChildren
        lifecycle.addObserver(
            LifecycleEventObserver { _, event ->
                when (event) {
                    // Not before: subclasses are fully initialised once they are created
                    Lifecycle.Event.ON_CREATE -> syncChildren()
                    Lifecycle.Event.ON_DESTROY -> {
                        childCallbacks.clear()
                        childrenById.keys.toList().forEach(::destroyChild)
                        mutableChildren.value = emptyList()
                    }
                    else -> Unit
                }
            }
        )
    }

    abstract fun resolve(navTarget: NavTarget, buildContext: BuildContext): Node

    private fun allEntries(): List<BackStack.Entry<NavTarget>> = backstack.entries + listOfNotNull(overlay.entry)

    /**
     * Create the children of the new entries and destroy the ones of the removed entries, then notify the observers.
     * Children still displayed (animating out) are destroyed once they leave the composition.
     */
    private fun syncChildren() {
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.CREATED)) return
        if (isSyncingChildren) {
            // Navigation from a resolve() or a callback, handle it once the current sync is done
            isSyncChildrenPending = true
            return
        }
        isSyncingChildren = true
        try {
            do {
                isSyncChildrenPending = false
                val entries = allEntries()
                val ids = entries.mapTo(HashSet()) { it.id }
                childrenById.keys
                    .filter { it !in ids && it !in composedChildIds }
                    .forEach(::destroyChild)
                val newChildren = entries
                    .filter { it.id !in childrenById }
                    .map { Child(it.target, createChild(it)) }
                mutableChildren.value = entries.mapNotNull { entry -> childrenById[entry.id]?.let { Child(entry.target, it) } }
                newChildren.forEach { child -> childCallbacks.toList().forEach { it.onChildAttached(child.node, mutableChildren.value) } }
            } while (isSyncChildrenPending)
        } finally {
            isSyncingChildren = false
        }
    }

    override fun saveInstanceState(): Bundle = Bundle().apply {
        putBundle(KEY_BACKSTACK, backstack.saveInstanceState())
        putBundle(KEY_OVERLAY, overlay.saveInstanceState())
        putBundle(
            KEY_CHILDREN,
            Bundle().apply {
                allEntries().forEach { entry ->
                    childrenById[entry.id]?.let { putBundle(entry.id, it.saveInstanceState()) }
                }
            }
        )
    }

    // Children are normally already created by syncChildren, but the composition can happen before this node is created
    private fun childFor(entry: BackStack.Entry<NavTarget>): Node = childrenById[entry.id] ?: createChild(entry)

    private fun createChild(entry: BackStack.Entry<NavTarget>): Node {
        val childBuildContext = BuildContext(
            parent = this,
            savedState = savedChildrenState?.getBundle(entry.id),
            onNavigateUp = {
                // Same behaviour as Appyx: handle it here if possible, otherwise let our own parent handle it
                if (!handleBack()) navigateUp()
            },
            appyxHost = appyxHost,
        )
        return resolve(entry.target, childBuildContext).apply {
            updateLifecycleState(Lifecycle.State.CREATED)
            childrenById[entry.id] = this
        }
    }

    /**
     * Hide the overlay if it's shown, otherwise pop the back stack.
     * @return false if there was nothing to do, i.e. the back stack only has its root and no overlay is shown.
     */
    private fun handleBack(): Boolean = overlay.hide() || backstack.pop()

    private fun destroyChild(id: String) {
        Timber.v("Destroying child $id of ${this::class.java.simpleName}")
        childrenById.remove(id)?.updateLifecycleState(Lifecycle.State.DESTROYED)
    }

    /**
     * Run [action] (e.g. `backstack.push(...)`) and return the last child of type [N], failing if there is none after [timeoutMillis].
     */
    suspend inline fun <reified N : Node> attachChild(
        timeoutMillis: Long = ATTACH_CHILD_TIMEOUT_MILLIS,
        crossinline action: () -> Unit,
    ): N = withContext(lifecycleScope.coroutineContext) {
        action()
        withTimeoutOrNull(timeoutMillis) { waitForChildAttached<N>() }
            ?: error("Expected child of type [${N::class.java}] was not found after executing action.")
    }

    /**
     * Wait until there is a child of type [N], and return the last one.
     */
    suspend inline fun <reified N : Node> waitForChildAttached(): N {
        return children
            .map { list -> list.lastOrNull { it.node is N }?.node as N? }
            .filterNotNull()
            .first()
    }

    /**
     * Wait until the last child whose target matches [predicate] is of type [N], and return it.
     */
    suspend inline fun <reified N : Node> waitForChildAttached(crossinline predicate: (NavTarget) -> Boolean): N {
        return children
            .map { list -> list.lastOrNull { predicate(it.navTarget) }?.node as? N }
            .filterNotNull()
            .first()
    }

    /**
     * Wait until there is a child whose target matches [predicate].
     */
    suspend fun waitForNavTargetAttached(predicate: (NavTarget) -> Boolean) {
        children.first { list -> list.any { predicate(it.navTarget) } }
    }

    /**
     * Call [callback] for each child of type [klass], current and future, with a lifecycle which is the minimum of this node's
     * and the child's ones. Callbacks are removed when this node is destroyed.
     */
    fun <T : Any> whenChildAttached(klass: KClass<T>, callback: (Lifecycle, T) -> Unit) {
        registerChildCallback(
            object : ChildCallback<NavTarget> {
                override fun onChildAttached(newChild: Node, children: List<Child<NavTarget>>) {
                    klass.safeCast(newChild)?.let { callback(combinedLifecycle(newChild), it) }
                }
            }
        )
    }

    /**
     * Call [callback] for each pair of children of types [klass1] and [klass2], current and future, with a lifecycle which is the
     * minimum of this node's and the children's ones. Callbacks are removed when this node is destroyed.
     */
    fun <T1 : Any, T2 : Any> whenChildrenAttached(klass1: KClass<T1>, klass2: KClass<T2>, callback: (Lifecycle, T1, T2) -> Unit) {
        registerChildCallback(
            object : ChildCallback<NavTarget> {
                override fun onChildAttached(newChild: Node, children: List<Child<NavTarget>>) {
                    val others = children.map { it.node }.filter { it !== newChild }
                    klass1.safeCast(newChild)?.let { first ->
                        others.mapNotNull { klass2.safeCast(it) }.forEach { second ->
                            callback(combinedLifecycle(newChild, second as Node), first, second)
                        }
                    }
                    klass2.safeCast(newChild)?.let { second ->
                        others.mapNotNull { klass1.safeCast(it) }.forEach { first ->
                            callback(combinedLifecycle(first as Node, newChild), first, second)
                        }
                    }
                }
            }
        )
    }

    inline fun <reified T : Any> whenChildAttached(noinline callback: (Lifecycle, T) -> Unit) = whenChildAttached(T::class, callback)

    inline fun <reified T1 : Any, reified T2 : Any> whenChildrenAttached(noinline callback: (Lifecycle, T1, T2) -> Unit) =
        whenChildrenAttached(T1::class, T2::class, callback)

    private fun registerChildCallback(callback: ChildCallback<NavTarget>) {
        if (lifecycle.currentState == Lifecycle.State.DESTROYED) return
        childCallbacks += callback
        // Notify about the current children, each pair only once
        val current = mutableChildren.value
        current.forEachIndexed { index, child -> callback.onChildAttached(child.node, current.subList(0, index + 1)) }
    }

    private fun combinedLifecycle(vararg nodes: Node): Lifecycle {
        return MinimumCombinedLifecycleOwner(lifecycle, *nodes.map { it.lifecycle }.toTypedArray()).lifecycle
    }

    private interface ChildCallback<T : Parcelable> {
        fun onChildAttached(newChild: Node, children: List<Child<T>>)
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
            ),
            sceneStrategies = sceneStrategies,
            entryProvider = { entry ->
                NavEntry(
                    key = entry,
                    contentKey = entry.id,
                    metadata = if (entry == overlayEntry) FullScreenOverlaySceneStrategy.overlay() else emptyMap(),
                ) {
                    ChildView(entry)
                }
            },
        )
    }

    /**
     * Render the child of [entry], making its lifecycle follow the one Navigation 3 gives to its entry
     * (RESUMED when on top of the back stack, CREATED when popped and animating out, capped by this node's lifecycle).
     * A child removed from the back stack is destroyed once it leaves the composition, i.e. after its exit animation.
     */
    @Composable
    private fun ChildView(entry: BackStack.Entry<NavTarget>) {
        val child = remember(entry.id) { childFor(entry) }
        DisposableEffect(entry.id) {
            composedChildIds += entry.id
            onDispose {
                composedChildIds -= entry.id
                if (allEntries().none { it.id == entry.id }) destroyChild(entry.id)
            }
        }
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

/** Default timeout of [BaseFlowNode.attachChild]. */
const val ATTACH_CHILD_TIMEOUT_MILLIS = 400L
