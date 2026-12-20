/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.startchat.impl

import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import com.bumble.appyx.core.modality.BuildContext
import com.bumble.appyx.testing.junit4.util.MainDispatcherRule
import com.google.common.truth.Truth.assertThat
import io.element.android.features.createroom.test.FakeCreateRoomEntryPoint
import io.element.android.features.startchat.api.StartChatEntryPoint
import io.element.android.libraries.matrix.api.core.RoomIdOrAlias
import io.element.android.tests.testutils.lambda.lambdaError
import io.element.android.tests.testutils.node.TestHostParentNode
import io.element.android.tests.testutils.node.hostedNode
import org.junit.Rule
import org.junit.Test

class DefaultStartChatEntryPointTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun `test node builder`() {
        val entryPoint = DefaultStartChatEntryPoint()
        val parentNode = TestHostParentNode.create { buildContext, plugins ->
            StartChatFlowNode(
                buildContext = buildContext,
                plugins = plugins,
                createRoomEntryPoint = FakeCreateRoomEntryPoint(),
            )
        }
        val callback = object : StartChatEntryPoint.Callback {
            override fun onRoomCreated(roomIdOrAlias: RoomIdOrAlias, serverNames: List<String>) = lambdaError()
            override fun navigateToRoomDirectory() = lambdaError()
        }
        val result = entryPoint.createNode(
            parentNode = parentNode,
            buildContext = BuildContext.root(null),
            callback = callback,
        )
        assertThat(result.hostedNode()).isInstanceOf(StartChatFlowNode::class.java)
        assertThat(result.hostedNode().plugins).contains(callback)
    }
}
