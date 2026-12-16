/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.pushproviders.backgroundsync

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import io.element.android.libraries.core.extensions.runCatchingExceptions
import io.element.android.libraries.di.annotations.AppCoroutineScope
import io.element.android.libraries.di.annotations.ApplicationContext
import io.element.android.services.appnavstate.api.AppForegroundStateService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import timber.log.Timber
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Runs [BackgroundSyncService] while at least one session uses the background sync push provider, and stops it otherwise.
 */
@SingleIn(AppScope::class)
class BackgroundSyncServiceManager internal constructor(
    private val backgroundSyncStore: BackgroundSyncStore,
    private val appForegroundStateService: AppForegroundStateService,
    private val appCoroutineScope: CoroutineScope,
    private val startService: () -> Unit,
    private val stopService: () -> Unit,
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        backgroundSyncStore: BackgroundSyncStore,
        appForegroundStateService: AppForegroundStateService,
        @AppCoroutineScope appCoroutineScope: CoroutineScope,
    ) : this(
        backgroundSyncStore = backgroundSyncStore,
        appForegroundStateService = appForegroundStateService,
        appCoroutineScope = appCoroutineScope,
        startService = { ContextCompat.startForegroundService(context, Intent(context, BackgroundSyncService::class.java)) },
        stopService = { context.stopService(Intent(context, BackgroundSyncService::class.java)) },
    )

    private val isObserving = AtomicBoolean(false)

    /**
     * Start or stop the service according to the sessions using the background sync push provider, now and every time they change.
     * To be called once when the app process starts, calling it again has no effect.
     */
    fun observe() {
        if (!isObserving.compareAndSet(false, true)) return
        backgroundSyncStore.sessionIds
            .map { it.isNotEmpty() }
            .distinctUntilChanged()
            .onEach { isNeeded ->
                if (isNeeded) start() else stop()
            }
            .launchIn(appCoroutineScope)
        // The service may not have been allowed to start while the app was in background, try again once in foreground.
        appForegroundStateService.isInForeground
            .filter { it }
            .onEach { startIfNeeded() }
            .launchIn(appCoroutineScope)
    }

    /**
     * Start the service again if it is needed, for instance after a reboot, when the system lets the app start a foreground service.
     */
    fun startIfNeeded() {
        if (backgroundSyncStore.sessionIds.value.isNotEmpty()) {
            start()
        }
    }

    private fun start() {
        Timber.d("Starting the background sync service")
        // Starting a foreground service from background is not allowed in most cases, for instance when the process
        // has been started to handle a push for another session. The service will be started next time it is allowed.
        runCatchingExceptions(startService).onFailure {
            Timber.w(it, "Unable to start the background sync service")
        }
    }

    private fun stop() {
        Timber.d("Stopping the background sync service")
        runCatchingExceptions(stopService).onFailure {
            Timber.w(it, "Unable to stop the background sync service")
        }
    }
}
