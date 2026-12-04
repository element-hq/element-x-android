/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.location.impl.live

import android.app.Activity
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoSet
import dev.zacsweers.metro.binding
import io.element.android.features.enterprise.api.AppStartupHook

/**
 * Restore the live location shares of every session when the app starts, whatever the session displayed.
 */
@ContributesIntoSet(AppScope::class, binding = binding<AppStartupHook>())
class LiveLocationRestoreStartupHook(
    private val engine: LiveLocationShareEngine,
) : AppStartupHook {
    override suspend fun onAppStartup(activity: Activity) {
        engine.restore()
    }
}
