/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.tests.testutils.node

import com.bumble.appyx.core.modality.BuildContext
import com.bumble.appyx.core.node.EmptyNodeView
import com.bumble.appyx.core.node.Node
import io.element.android.libraries.architecture.nav3.AppyxHostNode
import io.element.android.libraries.architecture.nav3.AssistedNodeFactory
import io.element.android.libraries.architecture.nav3.NodeFactoriesBindings
import io.element.android.libraries.architecture.nav3.Plugin
import io.element.android.libraries.di.DependencyInjectionGraphOwner
import kotlin.reflect.KClass
import io.element.android.libraries.architecture.nav3.BuildContext as Nav3BuildContext
import io.element.android.libraries.architecture.nav3.Node as Nav3Node

/**
 * Same as [TestParentNode], for feature entry points returning a Navigation 3 based node wrapped in an [AppyxHostNode].
 */
class TestHostParentNode<Child : Nav3Node>(
    childNodeClass: KClass<out Nav3Node>,
    childNodeFactory: (buildContext: Nav3BuildContext, plugins: List<Plugin>) -> Child,
) : DependencyInjectionGraphOwner,
    Node(
        buildContext = BuildContext.root(savedStateMap = null),
        plugins = emptyList(),
        view = EmptyNodeView,
    ) {
    override val graph: NodeFactoriesBindings = NodeFactoriesBindings {
        mapOf(
            childNodeClass to AssistedNodeFactory { buildContext, plugins ->
                childNodeFactory(buildContext, plugins)
            }
        )
    }

    companion object {
        inline fun <reified Child : Nav3Node> create(
            noinline childNodeFactory: (buildContext: Nav3BuildContext, plugins: List<Plugin>) -> Child,
        ): TestHostParentNode<Child> {
            return TestHostParentNode(Child::class, childNodeFactory)
        }
    }
}

/**
 * Return the Navigation 3 based node hosted by this node, which must be an [AppyxHostNode].
 */
fun Node.hostedNode(): Nav3Node = (this as AppyxHostNode).hostedNode
