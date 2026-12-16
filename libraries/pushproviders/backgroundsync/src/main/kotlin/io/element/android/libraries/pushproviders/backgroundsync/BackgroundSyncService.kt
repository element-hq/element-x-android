/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.pushproviders.backgroundsync

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import dev.zacsweers.metro.Inject
import io.element.android.libraries.architecture.bindings
import io.element.android.libraries.core.coroutine.CoroutineDispatchers
import io.element.android.libraries.core.coroutine.childScope
import io.element.android.libraries.core.extensions.runCatchingExceptions
import io.element.android.libraries.core.meta.BuildMeta
import io.element.android.libraries.designsystem.utils.CommonDrawables
import io.element.android.libraries.di.annotations.AppCoroutineScope
import io.element.android.libraries.matrix.api.MatrixClientProvider
import io.element.android.libraries.push.api.notifications.ForegroundServiceType
import io.element.android.libraries.push.api.notifications.NotificationIdProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import timber.log.Timber

private const val CHANNEL_ID = "background_sync_channel"

/**
 * Foreground service keeping the app alive while at least one session uses the background sync push provider.
 *
 * It restores the clients of these sessions, so their sync starts, and [io.element.android.libraries.pushproviders.api.BackgroundSyncSessions]
 * keeps their sync running while the app is in background. The notifications are then received from the sync.
 */
class BackgroundSyncService : Service() {
    @Inject lateinit var backgroundSyncStore: BackgroundSyncStore
    @Inject lateinit var matrixClientProvider: MatrixClientProvider
    @Inject lateinit var buildMeta: BuildMeta
    @Inject lateinit var coroutineDispatchers: CoroutineDispatchers

    @AppCoroutineScope
    @Inject lateinit var appCoroutineScope: CoroutineScope

    private var coroutineScope: CoroutineScope? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Timber.d("BackgroundSyncService onCreate")
        bindings<BackgroundSyncBindings>().inject(this)
        runCatchingExceptions {
            val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING
            } else {
                0
            }
            ServiceCompat.startForeground(
                this,
                NotificationIdProvider.getForegroundServiceNotificationId(ForegroundServiceType.BACKGROUND_SYNC),
                createNotification(),
                serviceType,
            )
        }
            .onSuccess { keepSessionsSyncing() }
            .onFailure {
                Timber.e(it, "Unable to start the background sync service in foreground")
                stopSelf()
            }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Restarted by the system if killed, until the manager stops it.
        return START_STICKY
    }

    override fun onDestroy() {
        Timber.d("BackgroundSyncService onDestroy")
        coroutineScope?.cancel()
        coroutineScope = null
        super.onDestroy()
    }

    private fun keepSessionsSyncing() {
        val scope = appCoroutineScope.childScope(coroutineDispatchers.io, "BackgroundSyncService")
        coroutineScope = scope
        backgroundSyncStore.sessionIds
            .onEach { sessionIds ->
                if (sessionIds.isEmpty()) {
                    // Can happen when the system restarts the service after the last session stopped using background sync.
                    Timber.d("No session uses background sync, stopping the service")
                    stopSelf()
                    return@onEach
                }
                for (sessionId in sessionIds) {
                    // Restoring the client also starts its sync, which then keeps running since the session uses background sync.
                    scope.launch {
                        matrixClientProvider.getOrRestore(sessionId)
                            .onFailure { Timber.e(it, "Unable to restore session $sessionId for background sync") }
                    }
                }
            }
            .launchIn(scope)
    }

    private fun createNotification(): Notification {
        val notificationManager = NotificationManagerCompat.from(this)
        if (notificationManager.getNotificationChannel(CHANNEL_ID) == null) {
            notificationManager.createNotificationChannel(
                NotificationChannelCompat.Builder(CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_MIN)
                    .setName(getString(R.string.push_provider_background_sync_notification_channel_name_android).ifEmpty { "Background sync" })
                    .setShowBadge(false)
                    .build()
            )
        }
        val contentIntent = packageManager.getLaunchIntentForPackage(packageName)?.let { launchIntent ->
            PendingIntent.getActivity(this, 0, launchIntent, PendingIntent.FLAG_IMMUTABLE)
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(CommonDrawables.ic_notification)
            .setContentTitle(getString(R.string.push_provider_background_sync_notification_title_android))
            .setContentText(getString(R.string.push_provider_background_sync_notification_message_android, buildMeta.applicationName))
            .setContentIntent(contentIntent)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setOngoing(true)
            .setShowWhen(false)
            .build()
    }
}
