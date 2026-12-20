/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.architecture.nav3

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry

/**
 * A [LifecycleOwner] whose state is always the lowest state of [lifecycles]. Once destroyed, it stays destroyed.
 */
internal class MinimumCombinedLifecycleOwner(
    private vararg val lifecycles: Lifecycle,
) : LifecycleOwner {
    private val registry = LifecycleRegistry.createUnsafe(this)
    private val observer = LifecycleEventObserver { _, _ -> update() }

    override val lifecycle: Lifecycle
        get() = registry

    init {
        lifecycles.forEach { it.addObserver(observer) }
        update()
    }

    private fun update() {
        val current = registry.currentState
        if (current == Lifecycle.State.DESTROYED) return
        val target = lifecycles.minOf { it.currentState }
        if (target == Lifecycle.State.DESTROYED) {
            if (current == Lifecycle.State.INITIALIZED) registry.currentState = Lifecycle.State.CREATED
            registry.currentState = Lifecycle.State.DESTROYED
            lifecycles.forEach { it.removeObserver(observer) }
        } else {
            registry.currentState = target
        }
    }
}
