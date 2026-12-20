/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.architecture.nav3

import android.os.Bundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.bumble.appyx.core.navigation.model.permanent.PermanentNavModel
import com.bumble.appyx.core.node.ParentNode
import com.bumble.appyx.core.state.MutableSavedStateMap
import io.element.android.libraries.architecture.bindings
import io.element.android.libraries.core.data.tryOrNull
import com.bumble.appyx.core.modality.BuildContext as AppyxBuildContext
import com.bumble.appyx.core.node.Node as AppyxNode
import com.bumble.appyx.core.plugin.Plugin as AppyxPlugin

/**
 * Temporary bridge used while migrating: an Appyx [AppyxNode] hosting a Navigation 3 based [Node].
 *
 * It lets a migrated flow be plugged anywhere in the existing Appyx hierarchy, which allows migrating bottom-up:
 * - the hosted node follows this node's lifecycle,
 * - its state is saved in this node's Appyx saved state,
 * - DI graphs are looked up in the Appyx hierarchy,
 * - when it navigates up, the Appyx parent handles it.
 *
 * It's a [ParentNode] (without navigation model) only so it can be the Appyx ancestor of the Appyx nodes hosted below
 * it with [AppyxChildNode], which gives them access to the real Appyx hierarchy (integration point, DI graphs...).
 *
 * Use [createHostedNode] to create one.
 */
class AppyxHostNode(
    buildContext: AppyxBuildContext,
    plugins: List<AppyxPlugin>,
    parentNode: AppyxNode?,
    nodeFactory: (BuildContext) -> Node,
) : ParentNode<Unit>(
    navModel = PermanentNavModel(emptySet(), null),
    buildContext = buildContext,
    plugins = plugins,
) {
    // Appyx bindings are looked up from the parent which created this node, like Appyx's `createNode` does.
    private val appyxBindingsProvider = object : BindingsProvider {
        override fun <T : Any> findBindings(klass: Class<T>): T? = tryOrNull { (parentNode ?: this@AppyxHostNode).bindings(klass) }
    }

    val hostedNode: Node = nodeFactory(
        BuildContext(
            parent = appyxBindingsProvider,
            savedState = buildContext.savedStateMap?.get(KEY_HOSTED_NODE_STATE) as? Bundle,
            onNavigateUp = ::navigateUp,
            appyxHost = this,
        )
    )

    init {
        lifecycle.addObserver(
            LifecycleEventObserver { _, _ -> hostedNode.updateLifecycleState(lifecycle.currentState) }
        )
    }

    override fun resolve(navTarget: Unit, buildContext: AppyxBuildContext): AppyxNode = error("AppyxHostNode has no Appyx children")

    override fun onSaveInstanceState(state: MutableSavedStateMap) {
        super.onSaveInstanceState(state)
        state[KEY_HOSTED_NODE_STATE] = hostedNode.saveInstanceState()
    }

    @Composable
    override fun View(modifier: Modifier) {
        CompositionLocalProvider(LocalLifecycleOwner provides hostedNode) {
            hostedNode.View(modifier)
        }
    }

    private companion object {
        const val KEY_HOSTED_NODE_STATE = "nav3.hosted_node"
    }
}

/**
 * Create a Navigation 3 based [Node] of type [N] and wrap it in an [AppyxHostNode] so it can be returned
 * from an Appyx `resolve` or a `FeatureEntryPoint`.
 */
inline fun <reified N : Node> AppyxNode.createHostedNode(
    buildContext: AppyxBuildContext,
    plugins: List<Plugin> = emptyList(),
): AppyxHostNode {
    return AppyxHostNode(buildContext = buildContext, plugins = emptyList(), parentNode = this) { hostBuildContext ->
        checkNotNull(hostBuildContext.parent).createNode<N>(hostBuildContext, plugins)
    }
}
