/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.architecture.nav3

import android.os.Parcelable
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import com.google.common.truth.Truth.assertThat
import io.element.android.libraries.core.extensions.runCatchingExceptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.parcelize.Parcelize
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class BaseFlowNodeTest {
    sealed interface Target : Parcelable {
        @Parcelize data object Root : Target

        @Parcelize data class Details(val id: String) : Target

        @Parcelize data object Dialog : Target
    }

    private open class TestNode(buildContext: BuildContext) : Node(buildContext) {
        @Composable
        override fun View(modifier: Modifier) = Unit
    }

    private class RootNode(buildContext: BuildContext) : TestNode(buildContext)

    private class DetailsNode(buildContext: BuildContext, val id: String) : TestNode(buildContext)

    private class DialogNode(buildContext: BuildContext) : TestNode(buildContext)

    private class TestFlowNode(buildContext: BuildContext) : BaseFlowNode<Target>(
        initialElement = Target.Root,
        buildContext = buildContext,
        plugins = emptyList(),
    ) {
        val resolved = mutableListOf<Target>()

        override fun resolve(navTarget: Target, buildContext: BuildContext): Node {
            resolved += navTarget
            return when (navTarget) {
                Target.Root -> RootNode(buildContext)
                is Target.Details -> DetailsNode(buildContext, navTarget.id)
                Target.Dialog -> DialogNode(buildContext)
            }
        }

        @Composable
        override fun View(modifier: Modifier) = Unit
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createFlowNode(
        state: Lifecycle.State = Lifecycle.State.CREATED,
        savedState: android.os.Bundle? = null,
    ) = TestFlowNode(BuildContext(parent = null, savedState = savedState, onNavigateUp = {})).apply {
        updateLifecycleState(state)
    }

    private val TestFlowNode.childNodes get() = children.value.map { it.node }

    @Test
    fun `children are only created once the flow node is created`() {
        val flowNode = TestFlowNode(BuildContext(parent = null, savedState = null, onNavigateUp = {}))
        assertThat(flowNode.resolved).isEmpty()
        flowNode.updateLifecycleState(Lifecycle.State.CREATED)
        assertThat(flowNode.resolved).containsExactly(Target.Root)
        assertThat(flowNode.childNodes.single()).isInstanceOf(RootNode::class.java)
        assertThat(flowNode.childNodes.single().lifecycle.currentState).isEqualTo(Lifecycle.State.CREATED)
    }

    @Test
    fun `children are created right away, without composition`() {
        val flowNode = createFlowNode()
        flowNode.backstack.push(Target.Details("a"))
        flowNode.overlay.show(Target.Dialog)
        assertThat(flowNode.children.value.map { it.navTarget }).containsExactly(Target.Root, Target.Details("a"), Target.Dialog).inOrder()
    }

    @Test
    fun `children removed while not displayed are destroyed right away`() {
        val flowNode = createFlowNode()
        flowNode.backstack.push(Target.Details("a"))
        val details = flowNode.childNodes.last()
        flowNode.backstack.pop()
        assertThat(details.lifecycle.currentState).isEqualTo(Lifecycle.State.DESTROYED)
        assertThat(flowNode.childNodes).hasSize(1)
    }

    @Test
    fun `destroying the flow node destroys its children`() {
        val flowNode = createFlowNode()
        flowNode.backstack.push(Target.Details("a"))
        val nodes = flowNode.childNodes
        flowNode.updateLifecycleState(Lifecycle.State.DESTROYED)
        assertThat(nodes.map { it.lifecycle.currentState }).containsExactly(Lifecycle.State.DESTROYED, Lifecycle.State.DESTROYED)
        assertThat(flowNode.children.value).isEmpty()
    }

    @Test
    fun `attachChild runs the action and returns the new child`() = runTest {
        val flowNode = createFlowNode()
        val node = flowNode.attachChild<DetailsNode> { flowNode.backstack.push(Target.Details("a")) }
        assertThat(node.id).isEqualTo("a")
        assertThat(flowNode.childNodes.last()).isSameInstanceAs(node)
    }

    @Test
    fun `attachChild fails if the action does not create the expected child`() = runTest {
        val flowNode = createFlowNode()
        val result = runCatchingExceptions { flowNode.attachChild<DialogNode>(timeoutMillis = 10) { flowNode.backstack.push(Target.Details("a")) } }
        assertThat(result.exceptionOrNull()).isInstanceOf(IllegalStateException::class.java)
    }

    @Test
    fun `waitForChildAttached with a predicate waits for the matching child`() = runTest {
        val flowNode = createFlowNode()
        val deferred = async { flowNode.waitForChildAttached<DetailsNode> { it == Target.Details("b") } }
        flowNode.backstack.push(Target.Details("a"))
        assertThat(deferred.isCompleted).isFalse()
        flowNode.backstack.push(Target.Details("b"))
        assertThat(deferred.await().id).isEqualTo("b")
    }

    @Test
    fun `waitForNavTargetAttached waits for the target`() = runTest {
        val flowNode = createFlowNode()
        val deferred = async { flowNode.waitForNavTargetAttached { it is Target.Dialog } }
        assertThat(deferred.isCompleted).isFalse()
        flowNode.overlay.show(Target.Dialog)
        deferred.await()
    }

    @Test
    fun `whenChildAttached is called for current and future children, until the flow node is destroyed`() {
        val flowNode = createFlowNode(state = Lifecycle.State.RESUMED)
        val attached = mutableListOf<Pair<Lifecycle, DetailsNode>>()
        flowNode.backstack.push(Target.Details("a"))
        flowNode.whenChildAttached<DetailsNode> { lifecycle, node -> attached += lifecycle to node }
        flowNode.backstack.push(Target.Details("b"))
        assertThat(attached.map { it.second.id }).containsExactly("a", "b").inOrder()
        // The lifecycle is the minimum of the flow node's and the child's ones
        assertThat(attached.first().first.currentState).isEqualTo(Lifecycle.State.CREATED)
        flowNode.updateLifecycleState(Lifecycle.State.DESTROYED)
        assertThat(attached.map { it.first.currentState }).containsExactly(Lifecycle.State.DESTROYED, Lifecycle.State.DESTROYED)
    }

    @Test
    fun `whenChildrenAttached is called once for each pair`() {
        val flowNode = createFlowNode()
        val pairs = mutableListOf<Pair<RootNode, DetailsNode>>()
        flowNode.backstack.push(Target.Details("a"))
        flowNode.whenChildrenAttached<RootNode, DetailsNode> { _, root, details -> pairs += root to details }
        flowNode.backstack.push(Target.Details("b"))
        assertThat(pairs.map { it.second.id }).containsExactly("a", "b").inOrder()
        assertThat(pairs.map { it.first }.toSet()).hasSize(1)
    }

    @Test
    fun `navigating from a callback is handled after the current change`() {
        val flowNode = createFlowNode()
        flowNode.whenChildAttached<DetailsNode> { _, node -> if (node.id == "a") flowNode.overlay.show(Target.Dialog) }
        flowNode.backstack.push(Target.Details("a"))
        assertThat(flowNode.children.value.map { it.navTarget }).containsExactly(Target.Root, Target.Details("a"), Target.Dialog).inOrder()
    }

    @Test
    fun `children are recreated with their state after a restoration`() {
        val flowNode = createFlowNode()
        flowNode.backstack.push(Target.Details("a"))
        val restored = createFlowNode(savedState = flowNode.saveInstanceState())
        assertThat(restored.children.value.map { it.navTarget }).containsExactly(Target.Root, Target.Details("a")).inOrder()
    }
}
