/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.architecture.nav3

import android.os.Bundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import io.element.android.libraries.di.DependencyInjectionGraphOwner

/**
 * Marker interface for objects passed to a [Node] at creation time (inputs, callbacks...).
 *
 * While migrating, this is an alias of Appyx's `Plugin` so the `Callback` and `Params` types exposed by feature APIs
 * (`FooEntryPoint.Callback : Plugin`) can be given to both Appyx and Navigation 3 nodes. Once Appyx is gone,
 * it becomes a plain `interface Plugin` and nothing else needs to change.
 */
typealias Plugin = com.bumble.appyx.core.plugin.Plugin

/**
 * Inputs of a [Node]. Retrieve them with [Node.inputs]. Aliased for the same reason as [Plugin].
 */
typealias NodeInputs = io.element.android.libraries.architecture.NodeInputs

/**
 * Something that can provide DI bindings (graphs) to the [Node]s below it.
 */
interface BindingsProvider {
    fun <T : Any> findBindings(klass: Class<T>): T?
}

/**
 * Everything a [Node] needs from its parent. Replaces Appyx's `BuildContext`.
 *
 * @param parent used to look up DI graphs, walking up the hierarchy.
 * @param savedState the state returned by [Node.saveInstanceState] before a process death / activity recreation, if any.
 * @param onNavigateUp what to do when this node calls [Node.navigateUp].
 */
class BuildContext(
    val parent: BindingsProvider?,
    val savedState: Bundle?,
    val onNavigateUp: () -> Unit,
)

/**
 * Navigation-library-agnostic replacement for Appyx's `Node`.
 *
 * It keeps the shape Element X features already use (constructor with `buildContext` and `plugins`, a `View` composable,
 * a [Lifecycle], `inputs()`, `callback()`, `navigateUp()`), so moving a Node from Appyx to this class is mostly a matter of
 * changing imports. Instances are created by Metro through the factories generated for `@ContributesNode`.
 *
 * The lifecycle is driven by the parent: a [BaseFlowNode] mirrors the lifecycle Navigation 3 gives each entry,
 * and [AppyxHostNode] mirrors the Appyx host's lifecycle.
 */
@Stable
abstract class Node(
    private val buildContext: BuildContext,
    val plugins: List<Plugin> = emptyList(),
) : LifecycleOwner, BindingsProvider {
    // Not tied to the main thread so nodes can be used in JVM unit tests, like Appyx nodes.
    private val lifecycleRegistry = LifecycleRegistry.createUnsafe(this)

    override val lifecycle: Lifecycle
        get() = lifecycleRegistry

    @Composable
    abstract fun View(modifier: Modifier)

    /**
     * Ask the parent to navigate up (pop this node, or propagate further up if it can't).
     */
    fun navigateUp() = buildContext.onNavigateUp()

    /**
     * Save the state needed to recreate this node. It will be given back in [BuildContext.savedState].
     */
    open fun saveInstanceState(): Bundle = Bundle()

    override fun <T : Any> findBindings(klass: Class<T>): T? {
        val ownGraph = (this as? DependencyInjectionGraphOwner)?.graph
        val ownBindings = (ownGraph as? Collection<*> ?: listOfNotNull(ownGraph)).filterIsInstance(klass).firstOrNull()
        return ownBindings ?: buildContext.parent?.findBindings(klass)
    }

    /**
     * Move the lifecycle to [state]. A destroyed node stays destroyed.
     */
    fun updateLifecycleState(state: Lifecycle.State) {
        val current = lifecycleRegistry.currentState
        if (current == state || current == Lifecycle.State.DESTROYED) return
        if (current == Lifecycle.State.INITIALIZED && state == Lifecycle.State.DESTROYED) {
            // LifecycleRegistry can't go from INITIALIZED to DESTROYED directly
            lifecycleRegistry.currentState = Lifecycle.State.CREATED
        }
        lifecycleRegistry.currentState = state
    }
}

inline fun <reified I : NodeInputs> Node.inputs(): I {
    return requireNotNull(plugins.filterIsInstance<I>().firstOrNull()) { "Make sure to actually pass NodeInputs plugin to your node" }
}

inline fun <reified I : Plugin> Node.callback(): I {
    return requireNotNull(plugins.filterIsInstance<I>().singleOrNull()) { "Make sure to actually pass a Callback plugin to your node" }
}

inline fun <reified T : Any> BindingsProvider.bindings(): T {
    return findBindings(T::class.java) ?: error("Unable to find bindings for ${T::class.java.name}")
}
