/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.x.initializer

import android.content.Context
import androidx.startup.Initializer
import io.element.android.features.location.impl.live.LiveLocationBindings
import io.element.android.libraries.architecture.bindings

/**
 * Restore the live location shares of every session when the process starts, whatever the session displayed.
 */
class LiveLocationRestoreInitializer : Initializer<Unit> {
    override fun create(context: Context) {
        context.bindings<LiveLocationBindings>().liveLocationShareEngine().restoreInBackground()
    }

    override fun dependencies(): List<Class<out Initializer<*>>> = emptyList()
}
