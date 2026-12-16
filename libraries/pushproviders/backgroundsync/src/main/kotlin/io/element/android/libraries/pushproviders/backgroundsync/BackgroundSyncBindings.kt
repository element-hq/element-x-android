/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.pushproviders.backgroundsync

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.BindingContainer
import dev.zacsweers.metro.Binds
import dev.zacsweers.metro.ContributesTo
import io.element.android.libraries.pushproviders.api.BackgroundSyncSessions

@ContributesTo(AppScope::class)
interface BackgroundSyncBindings {
    fun inject(service: BackgroundSyncService)
    fun inject(receiver: BackgroundSyncStartReceiver)
    fun backgroundSyncServiceManager(): BackgroundSyncServiceManager
}

@BindingContainer
@ContributesTo(AppScope::class)
interface BackgroundSyncBindingContainer {
    @Binds
    fun bindBackgroundSyncSessions(store: BackgroundSyncStore): BackgroundSyncSessions
}
