/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.architecture.nav3

import android.annotation.SuppressLint
import android.os.Bundle
import android.os.Parcelable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.ui.Modifier
import androidx.core.os.BundleCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.bumble.appyx.core.modality.AncestryInfo
import com.bumble.appyx.core.navigation.model.permanent.PermanentNavModel
import com.bumble.appyx.core.node.ParentNode
import com.bumble.appyx.core.node.build
import com.bumble.appyx.core.state.SavedStateMap
import com.bumble.appyx.utils.customisations.NodeCustomisationDirectoryImpl
import io.element.android.libraries.di.DependencyInjectionGraphOwner
import kotlinx.parcelize.Parcelize
import kotlinx.parcelize.RawValue
import com.bumble.appyx.core.modality.BuildContext as AppyxBuildContext
import com.bumble.appyx.core.node.Node as AppyxNode

/**
 * Temporary bridge used while migrating, the reverse of [AppyxHostNode]: a Navigation 3 based [Node] hosting an Appyx node,
 * typically one returned by a feature entry point which has not been migrated yet.
 *
 * The Appyx node is given an Appyx parent (a bridge [ParentNode] attached below the closest [AppyxHostNode]) so that:
 * - it finds the DI graphs of the Navigation 3 nodes above it, then the ones of the Appyx hierarchy,
 * - it gets the integration point of the Appyx hierarchy,
 * - when it navigates up (and can't handle it itself), the Navigation 3 parent handles it.
 *
 * Its lifecycle follows this node's lifecycle, and its state is saved with this node's state.
 *
 * Use [createAppyxChild] to create one.
 */
class AppyxChildNode(
    buildContext: BuildContext,
    appyxNodeFactory: (parentNode: AppyxNode, buildContext: AppyxBuildContext) -> AppyxNode,
) : Node(buildContext) {
    private val bridge = AppyxBridgeNode(
        buildContext = AppyxBuildContext(
            ancestryInfo = AncestryInfo.Child(checkNotNull(appyxHost) { "An AppyxChildNode must be below an AppyxHostNode" }),
            savedStateMap = null,
            customisations = NodeCustomisationDirectoryImpl(),
        ),
        graphs = ::graphsUpToAppyxHost,
        onUpNavigation = ::navigateUp,
    ).build()

    val appyxNode: AppyxNode = appyxNodeFactory(
        bridge,
        AppyxBuildContext(
            ancestryInfo = AncestryInfo.Child(bridge),
            savedStateMap = buildContext.savedState?.let(::restoreAppyxState),
            customisations = NodeCustomisationDirectoryImpl(),
        ),
    ).build()

    init {
        lifecycle.addObserver(
            LifecycleEventObserver { _, _ ->
                val state = lifecycle.currentState
                if (state == Lifecycle.State.DESTROYED) {
                    appyxNode.updateLifecycleState(state)
                    bridge.updateLifecycleState(state)
                } else {
                    // The parent first when going up
                    bridge.updateLifecycleState(state)
                    appyxNode.updateLifecycleState(state)
                }
            }
        )
    }

    override fun saveInstanceState(): Bundle = Bundle().apply {
        // Accept everything, like Appyx does when saving in a Bundle. Values which can't be put in a Parcel will fail when the Bundle is written.
        val appyxState = appyxNode.saveInstanceState(SaverScope { true })
        putParcelable(KEY_APPYX_STATE, AppyxSavedState(appyxState))
    }

    @Composable
    override fun View(modifier: Modifier) {
        // Compose() provides LocalNode and the Appyx node as LocalLifecycleOwner, and registers its back press handlers
        appyxNode.Compose(modifier)
    }

    private fun restoreAppyxState(bundle: Bundle): SavedStateMap? {
        bundle.classLoader = AppyxSavedState::class.java.classLoader
        return BundleCompat.getParcelable(bundle, KEY_APPYX_STATE, AppyxSavedState::class.java)?.map
    }

    private companion object {
        const val KEY_APPYX_STATE = "nav3.appyx_child"
    }
}

/**
 * Host the Appyx node created by [factory] (usually with a feature entry point) in this Navigation 3 based flow.
 * To be used in [BaseFlowNode.resolve].
 */
fun createAppyxChild(
    buildContext: BuildContext,
    factory: (parentNode: AppyxNode, buildContext: AppyxBuildContext) -> AppyxNode,
): Node = AppyxChildNode(buildContext, factory)

/**
 * The Appyx parent of the node hosted by [AppyxChildNode]. It has no navigation model, its only purpose is to be the
 * link between the Appyx node and the Navigation 3 hierarchy.
 */
private class AppyxBridgeNode(
    buildContext: AppyxBuildContext,
    private val graphs: () -> List<Any>,
    private val onUpNavigation: () -> Unit,
) : ParentNode<Unit>(
    navModel = PermanentNavModel(emptySet(), null),
    buildContext = buildContext,
),
    DependencyInjectionGraphOwner {
    // The graphs of the Navigation 3 nodes between the Appyx node and the AppyxHostNode. Bindings lookups then
    // continue in the Appyx hierarchy, from the AppyxHostNode.
    override val graph: Any
        get() = graphs()

    override fun resolve(navTarget: Unit, buildContext: AppyxBuildContext): AppyxNode = error("AppyxBridgeNode has no Appyx children")

    // Not calling super on purpose: it would let the Appyx ancestors of the AppyxHostNode handle it instead of the Navigation 3 parent
    @SuppressLint("MissingSuperCall")
    override fun performUpNavigation(): Boolean {
        onUpNavigation()
        return true
    }
}

@Parcelize
private class AppyxSavedState(
    val map: @RawValue SavedStateMap,
) : Parcelable
