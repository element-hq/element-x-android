/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.pushproviders.backgroundsync

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dev.zacsweers.metro.Inject
import io.element.android.libraries.architecture.bindings
import timber.log.Timber

/**
 * Starts [BackgroundSyncService] again after a reboot or an app update, which the system allows from these broadcasts.
 */
class BackgroundSyncStartReceiver : BroadcastReceiver() {
    @Inject lateinit var backgroundSyncServiceManager: BackgroundSyncServiceManager

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        Timber.d("BackgroundSyncStartReceiver received ${intent.action}")
        context.bindings<BackgroundSyncBindings>().inject(this)
        backgroundSyncServiceManager.startIfNeeded()
    }
}
