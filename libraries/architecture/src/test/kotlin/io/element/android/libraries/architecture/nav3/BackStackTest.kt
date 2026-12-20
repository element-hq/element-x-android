/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.architecture.nav3

import android.os.Parcelable
import com.google.common.truth.Truth.assertThat
import kotlinx.parcelize.Parcelize
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BackStackTest {
    sealed interface Target : Parcelable {
        @Parcelize data object A : Target

        @Parcelize data object B : Target

        @Parcelize data class C(val value: String) : Target
    }

    @Test
    fun `initial state contains the initial element`() {
        val backStack = BackStack<Target>(Target.A)
        assertThat(backStack.entries.map { it.target }).containsExactly(Target.A)
        assertThat(backStack.activeElement).isEqualTo(Target.A)
    }

    @Test
    fun `push, pop and replace`() {
        val backStack = BackStack<Target>(Target.A)
        backStack.push(Target.B)
        assertThat(backStack.activeElement).isEqualTo(Target.B)
        backStack.replace(Target.C("c"))
        assertThat(backStack.entries.map { it.target }).containsExactly(Target.A, Target.C("c")).inOrder()
        assertThat(backStack.pop()).isTrue()
        assertThat(backStack.pop()).isFalse()
        assertThat(backStack.entries.map { it.target }).containsExactly(Target.A)
    }

    @Test
    fun `same target pushed twice gets distinct ids`() {
        val backStack = BackStack<Target>(Target.A)
        backStack.push(Target.A)
        assertThat(backStack.entries.map { it.id }.toSet()).hasSize(2)
    }

    @Test
    fun `newRoot and singleTop`() {
        val backStack = BackStack<Target>(Target.A)
        backStack.push(Target.B)
        backStack.push(Target.C("c"))
        backStack.singleTop(Target.B)
        assertThat(backStack.entries.map { it.target }).containsExactly(Target.A, Target.B).inOrder()
        backStack.newRoot(Target.C("root"))
        assertThat(backStack.entries.map { it.target }).containsExactly(Target.C("root"))
    }

    @Test
    fun `state is restored with the same ids`() {
        val backStack = BackStack<Target>(Target.A)
        backStack.push(Target.C("c"))
        val restored = BackStack<Target>(Target.B, savedState = backStack.saveInstanceState())
        assertThat(restored.entries.toList()).isEqualTo(backStack.entries.toList())
    }
}
