/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.tests.testutils.node

import com.bumble.appyx.core.node.Node
import io.element.android.libraries.architecture.AssistedNodeFactory
import io.element.android.libraries.architecture.NodeFactoriesBindings
import kotlin.reflect.KClass
import io.element.android.libraries.architecture.nav3.AssistedNodeFactory as Nav3AssistedNodeFactory
import io.element.android.libraries.architecture.nav3.Node as Nav3Node

class FakeNodeFactoriesBindings(
    private val nodeFactories: Map<KClass<out Node>, AssistedNodeFactory<*>>,
    private val nav3NodeFactories: Map<KClass<out Nav3Node>, Nav3AssistedNodeFactory<*>> = emptyMap(),
) : NodeFactoriesBindings {
    override fun nodeFactories() = nodeFactories

    override fun nav3NodeFactories() = nav3NodeFactories
}
