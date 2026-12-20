/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.architecture.nav3

import android.os.Bundle
import android.os.Parcelable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.os.BundleCompat

/**
 * A single slot displayed full screen on top of the [BackStack] of a [BaseFlowNode], like Appyx's `Overlay` nav model.
 *
 * - [show] replaces whatever is currently displayed (no-op if the same target is already shown),
 * - [hide] removes it; back presses hide it before popping the back stack,
 * - the back stack below keeps its state, and can still be changed while the overlay is displayed.
 */
@Stable
class Overlay<T : Parcelable>(
    savedState: Bundle? = null,
) {
    var entry: BackStack.Entry<T>? by mutableStateOf(savedState?.let(::restore))
        private set

    /** Called after each change, used by [BaseFlowNode] to create the children right away. */
    internal var onChange: (() -> Unit)? = null

    val isShown: Boolean
        get() = entry != null

    fun show(target: T) {
        if (entry?.target == target) return
        entry = BackStack.Entry.create(target)
        onChange?.invoke()
    }

    /**
     * @return true if something was hidden.
     */
    fun hide(): Boolean {
        if (entry == null) return false
        entry = null
        onChange?.invoke()
        return true
    }

    fun saveInstanceState(): Bundle = Bundle().apply {
        entry?.let {
            putString(KEY_ID, it.id)
            putParcelable(KEY_TARGET, it.target)
        }
    }

    private fun restore(bundle: Bundle): BackStack.Entry<T>? {
        bundle.classLoader = Overlay::class.java.classLoader
        val id = bundle.getString(KEY_ID) ?: return null
        @Suppress("UNCHECKED_CAST")
        val target = BundleCompat.getParcelable(bundle, KEY_TARGET, Parcelable::class.java) as? T ?: return null
        return BackStack.Entry(id, target)
    }

    private companion object {
        const val KEY_ID = "id"
        const val KEY_TARGET = "target"
    }
}
