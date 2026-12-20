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
class OverlayTest {
    sealed interface Target : Parcelable {
        @Parcelize data object A : Target

        @Parcelize data class B(val value: String) : Target
    }

    @Test
    fun `initially nothing is shown`() {
        val overlay = Overlay<Target>()
        assertThat(overlay.isShown).isFalse()
        assertThat(overlay.hide()).isFalse()
    }

    @Test
    fun `show replaces the current target`() {
        val overlay = Overlay<Target>()
        overlay.show(Target.A)
        val first = overlay.entry
        overlay.show(Target.B("b"))
        assertThat(overlay.entry?.target).isEqualTo(Target.B("b"))
        assertThat(overlay.entry?.id).isNotEqualTo(first?.id)
    }

    @Test
    fun `showing the same target again is a no-op`() {
        val overlay = Overlay<Target>()
        overlay.show(Target.A)
        val first = overlay.entry
        overlay.show(Target.A)
        assertThat(overlay.entry).isSameInstanceAs(first)
    }

    @Test
    fun `hide removes the target`() {
        val overlay = Overlay<Target>()
        overlay.show(Target.A)
        assertThat(overlay.hide()).isTrue()
        assertThat(overlay.isShown).isFalse()
    }

    @Test
    fun `state is restored with the same id`() {
        val overlay = Overlay<Target>()
        overlay.show(Target.B("b"))
        val restored = Overlay<Target>(savedState = overlay.saveInstanceState())
        assertThat(restored.entry).isEqualTo(overlay.entry)
        val empty = Overlay<Target>(savedState = Overlay<Target>().saveInstanceState())
        assertThat(empty.isShown).isFalse()
    }
}
