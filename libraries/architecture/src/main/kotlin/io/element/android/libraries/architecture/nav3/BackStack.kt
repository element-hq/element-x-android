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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.core.os.BundleCompat
import java.util.UUID

/**
 * A back stack of navigation targets, observable by Compose and usable as a Navigation 3 back stack.
 *
 * Each element gets a unique [Entry.id], used as the Navigation 3 `contentKey`, so the same target can be in the
 * stack several times (like Appyx's `BackStack`). The operations mirror Appyx's ones so call sites don't change.
 */
@Stable
class BackStack<T : Parcelable>(
    initialElement: T,
    savedState: Bundle? = null,
) {
    data class Entry<T : Parcelable>(
        val id: String,
        val target: T,
    ) {
        companion object {
            fun <T : Parcelable> create(target: T) = Entry(id = UUID.randomUUID().toString(), target = target)
        }
    }

    private val mutableEntries: SnapshotStateList<Entry<T>> = mutableStateListOf<Entry<T>>().apply {
        addAll(savedState?.let(::restore) ?: listOf(newEntry(initialElement)))
    }

    /** The current entries, observable by Compose. */
    val entries: List<Entry<T>>
        get() = mutableEntries

    /** Called after each change, used by [BaseFlowNode] to create the children right away. */
    internal var onChange: (() -> Unit)? = null

    val activeElement: T
        get() = entries.last().target

    fun push(target: T) = update {
        add(newEntry(target))
    }

    /**
     * Remove the last element, if it's not the only one.
     * @return true if an element was removed.
     */
    fun pop(): Boolean {
        if (mutableEntries.size <= 1) return false
        update { removeAt(lastIndex) }
        return true
    }

    fun replace(target: T) = update {
        set(lastIndex, newEntry(target))
    }

    fun newRoot(target: T) = update {
        clear()
        add(newEntry(target))
    }

    /**
     * If [target] is already in the stack, pop everything above it. Otherwise, push it.
     */
    fun singleTop(target: T) {
        val index = mutableEntries.indexOfLast { it.target == target }
        if (index == -1) {
            push(target)
        } else {
            update { removeRange(index + 1, size) }
        }
    }

    private inline fun update(block: SnapshotStateList<Entry<T>>.() -> Unit) {
        mutableEntries.block()
        onChange?.invoke()
    }

    fun saveInstanceState(): Bundle = Bundle().apply {
        putStringArrayList(KEY_IDS, ArrayList(entries.map { it.id }))
        putParcelableArrayList(KEY_TARGETS, ArrayList<Parcelable>(entries.map { it.target }))
    }

    private fun restore(bundle: Bundle): List<Entry<T>>? {
        bundle.classLoader = BackStack::class.java.classLoader
        val ids = bundle.getStringArrayList(KEY_IDS) ?: return null
        @Suppress("UNCHECKED_CAST")
        val targets = BundleCompat.getParcelableArrayList(bundle, KEY_TARGETS, Parcelable::class.java) as? List<T> ?: return null
        return ids.zip(targets) { id, target -> Entry(id, target) }.takeIf { it.isNotEmpty() }
    }

    private fun newEntry(target: T) = Entry.create(target)

    private companion object {
        const val KEY_IDS = "ids"
        const val KEY_TARGETS = "targets"
    }
}
