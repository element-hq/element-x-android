/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.migration.impl.migrations

import com.google.common.truth.Truth.assertThat
import io.element.android.features.lockscreen.test.FakeLockScreenService
import io.element.android.libraries.preferences.test.InMemoryAppPreferencesStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Test

class AppMigration14Test {
    @Test
    fun `migration on fresh install keeps the notification content visible`() = runTest {
        val appPreferencesStore = InMemoryAppPreferencesStore()
        val migration = AppMigration14(
            lockScreenService = FakeLockScreenService().apply { setIsPinSetup(true) },
            appPreferencesStore = appPreferencesStore,
        )
        migration.migrate(isFreshInstall = true)
        assertThat(appPreferencesStore.getShowNotificationContentFlow().first()).isTrue()
    }

    @Test
    fun `migration on upgrade hides the notification content when a pin is setup`() = runTest {
        val appPreferencesStore = InMemoryAppPreferencesStore()
        val migration = AppMigration14(
            lockScreenService = FakeLockScreenService().apply { setIsPinSetup(true) },
            appPreferencesStore = appPreferencesStore,
        )
        migration.migrate(isFreshInstall = false)
        assertThat(appPreferencesStore.getShowNotificationContentFlow().first()).isFalse()
    }

    @Test
    fun `migration on upgrade keeps the notification content visible when no pin is setup`() = runTest {
        val appPreferencesStore = InMemoryAppPreferencesStore()
        val migration = AppMigration14(
            lockScreenService = FakeLockScreenService().apply { setIsPinSetup(false) },
            appPreferencesStore = appPreferencesStore,
        )
        migration.migrate(isFreshInstall = false)
        assertThat(appPreferencesStore.getShowNotificationContentFlow().first()).isTrue()
    }
}
