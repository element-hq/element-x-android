/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.x.initializer

import android.content.Context
import androidx.startup.Initializer
import io.element.android.libraries.architecture.bindings
import io.element.android.libraries.pushproviders.backgroundsync.BackgroundSyncBindings

/**
 * Runs the background sync service while at least one session uses the background sync push provider.
 */
class BackgroundSyncInitializer : Initializer<Unit> {
    override fun create(context: Context) {
        context.bindings<BackgroundSyncBindings>().backgroundSyncServiceManager().observe()
    }

    override fun dependencies(): List<Class<out Initializer<*>>> = emptyList()
}
