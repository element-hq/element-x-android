/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.pushproviders.firebase

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Test

class DefaultUnregisterFirebaseSessionTest {
    @Test
    fun `unregister returns a failure instead of throwing when Google Play Services is not available`() = runTest {
        val sut = DefaultUnregisterFirebaseSession(
            isPlayServiceAvailable = FakeIsPlayServiceAvailable(isAvailable = false),
        )
        val result = sut()
        assertThat(result.isFailure).isTrue()
    }
}
