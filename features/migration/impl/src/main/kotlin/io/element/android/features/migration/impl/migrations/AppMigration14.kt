/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.migration.impl.migrations

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoSet
import io.element.android.features.lockscreen.api.LockScreenService
import io.element.android.libraries.preferences.api.store.AppPreferencesStore
import kotlinx.coroutines.flow.first

/**
 * Hiding the notification content used to be implied by setting up a PIN code. It is now a separate
 * setting, defaulting to showing the content, so carry the previous behaviour over for users who have a PIN.
 */
@ContributesIntoSet(AppScope::class)
class AppMigration14(
    private val lockScreenService: LockScreenService,
    private val appPreferencesStore: AppPreferencesStore,
) : AppMigration {
    override val order: Int = 14

    override suspend fun migrate(isFreshInstall: Boolean) {
        if (isFreshInstall) return
        if (lockScreenService.isPinSetup().first()) {
            appPreferencesStore.setShowNotificationContent(false)
        }
    }
}
