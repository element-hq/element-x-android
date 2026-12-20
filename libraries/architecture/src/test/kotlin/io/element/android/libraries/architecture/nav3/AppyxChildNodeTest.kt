/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.architecture.nav3

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import com.bumble.appyx.core.node.EmptyNodeView
import com.bumble.appyx.core.node.build
import com.google.common.truth.Truth.assertThat
import io.element.android.libraries.architecture.bindings
import io.element.android.libraries.di.DependencyInjectionGraphOwner
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import com.bumble.appyx.core.modality.BuildContext as AppyxBuildContext
import com.bumble.appyx.core.node.Node as AppyxNode

@RunWith(RobolectricTestRunner::class)
class AppyxChildNodeTest {
    private class Nav3Graph

    private class Nav3ParentNode(buildContext: BuildContext) : Node(buildContext), DependencyInjectionGraphOwner {
        override val graph = Nav3Graph()

        @Composable
        override fun View(modifier: Modifier) = Unit
    }

    private class AppyxLeafNode(buildContext: AppyxBuildContext) : AppyxNode(buildContext = buildContext, view = EmptyNodeView, plugins = emptyList())

    private val host = AppyxHostNode(
        buildContext = AppyxBuildContext.root(savedStateMap = null),
        plugins = emptyList(),
        parentNode = null,
        nodeFactory = ::Nav3ParentNode,
    ).build()

    private fun createAppyxChildNode(
        onNavigateUp: () -> Unit = {},
        savedState: android.os.Bundle? = null,
    ) = AppyxChildNode(
        buildContext = BuildContext(
            parent = host.hostedNode,
            savedState = savedState,
            onNavigateUp = onNavigateUp,
            appyxHost = host,
        ),
        appyxNodeFactory = { _, buildContext -> AppyxLeafNode(buildContext) },
    )

    @Test
    fun `the Appyx node finds the graphs of the Navigation 3 nodes above it`() {
        val node = createAppyxChildNode()
        assertThat(node.appyxNode.bindings<Nav3Graph>()).isSameInstanceAs((host.hostedNode as Nav3ParentNode).graph)
    }

    @Test
    fun `the Appyx node has the AppyxHostNode as Appyx ancestor`() {
        val node = createAppyxChildNode()
        assertThat(node.appyxNode.parent?.parent).isSameInstanceAs(host)
    }

    @Test
    fun `navigating up from the Appyx node is handled by the Navigation 3 parent`() {
        var navigateUpCount = 0
        val node = createAppyxChildNode(onNavigateUp = { navigateUpCount++ })
        node.appyxNode.navigateUp()
        assertThat(navigateUpCount).isEqualTo(1)
    }

    @Test
    fun `the Appyx node follows the lifecycle of the AppyxChildNode`() {
        val node = createAppyxChildNode()
        node.updateLifecycleState(Lifecycle.State.RESUMED)
        assertThat(node.appyxNode.lifecycle.currentState).isEqualTo(Lifecycle.State.RESUMED)
        node.updateLifecycleState(Lifecycle.State.CREATED)
        assertThat(node.appyxNode.lifecycle.currentState).isEqualTo(Lifecycle.State.CREATED)
        node.updateLifecycleState(Lifecycle.State.DESTROYED)
        assertThat(node.appyxNode.lifecycle.currentState).isEqualTo(Lifecycle.State.DESTROYED)
    }

    @Test
    fun `the Appyx node state is restored`() {
        val node = createAppyxChildNode()
        val restored = createAppyxChildNode(savedState = node.saveInstanceState())
        assertThat(restored.appyxNode.id).isEqualTo(node.appyxNode.id)
    }
}
