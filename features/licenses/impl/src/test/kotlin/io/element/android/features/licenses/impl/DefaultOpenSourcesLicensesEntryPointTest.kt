/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.licenses.impl

import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import com.bumble.appyx.core.modality.BuildContext
import com.bumble.appyx.core.node.EmptyNodeView
import com.bumble.appyx.core.node.Node
import com.bumble.appyx.testing.junit4.util.MainDispatcherRule
import com.google.common.truth.Truth.assertThat
import io.element.android.libraries.architecture.nav3.AppyxHostNode
import io.element.android.libraries.architecture.nav3.AssistedNodeFactory
import io.element.android.libraries.architecture.nav3.NodeFactoriesBindings
import io.element.android.libraries.di.DependencyInjectionGraphOwner
import org.junit.Rule
import org.junit.Test

class DefaultOpenSourcesLicensesEntryPointTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun `test node builder`() {
        val entryPoint = DefaultOpenSourcesLicensesEntryPoint()
        val parentNode = object : Node(BuildContext.root(null), plugins = emptyList(), view = EmptyNodeView), DependencyInjectionGraphOwner {
            override val graph = NodeFactoriesBindings {
                mapOf(DependenciesFlowNode::class to AssistedNodeFactory { buildContext, plugins -> DependenciesFlowNode(buildContext, plugins) })
            }
        }
        val result = entryPoint.createNode(parentNode, BuildContext.root(null))
        assertThat(result).isInstanceOf(AppyxHostNode::class.java)
        assertThat((result as AppyxHostNode).hostedNode).isInstanceOf(DependenciesFlowNode::class.java)
    }
}
