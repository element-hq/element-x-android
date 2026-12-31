/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.location.impl.live.service

import android.annotation.SuppressLint
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
import android.os.IBinder
import androidx.core.app.ServiceCompat
import dev.zacsweers.metro.Inject
import io.element.android.features.location.impl.common.userlocation.createLocationProvider
import io.element.android.features.location.impl.di.LocationBindings
import io.element.android.features.location.impl.live.LiveLocationShareEngine
import io.element.android.features.location.impl.live.notification.LiveLocationSharingNotificationCreator
import io.element.android.libraries.architecture.bindings
import io.element.android.libraries.core.coroutine.CoroutineDispatchers
import io.element.android.libraries.core.coroutine.childScope
import io.element.android.libraries.core.extensions.runCatchingExceptions
import io.element.android.libraries.di.annotations.AppCoroutineScope
import io.element.android.libraries.preferences.api.store.AppPreferencesStore
import io.element.android.libraries.push.api.notifications.ForegroundServiceType
import io.element.android.libraries.push.api.notifications.NotificationIdProvider
import io.element.android.services.appnavstate.api.AppForegroundStateService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import org.maplibre.compose.location.LocationAccuracy
import org.maplibre.compose.location.LocationEvent
import org.maplibre.compose.location.LocationRequest
import org.maplibre.compose.location.LocationUnavailableReason
import org.maplibre.spatialk.units.extensions.inMeters
import org.maplibre.spatialk.units.extensions.meters
import timber.log.Timber
import kotlin.time.Duration.Companion.seconds
import io.element.android.features.location.api.Location as ApiLocation

private const val UPDATE_INTERVAL_IN_SECOND = 10

class LiveLocationSharingService : Service() {
    @Inject lateinit var engine: LiveLocationShareEngine
    @Inject lateinit var notificationCreator: LiveLocationSharingNotificationCreator
    @Inject lateinit var appPreferencesStore: AppPreferencesStore
    @Inject lateinit var appForegroundStateService: AppForegroundStateService
    @Inject lateinit var coroutineDispatchers: CoroutineDispatchers

    @AppCoroutineScope
    @Inject lateinit var appCoroutineScope: CoroutineScope
    private lateinit var coroutineScope: CoroutineScope

    @Volatile
    private var unrecoverableErrorJob: Job? = null

    /** The id of the last start command received, 0 if none has been received yet. */
    @Volatile
    private var lastStartId = 0

    override fun onBind(p0: Intent?): IBinder? = null

    @OptIn(FlowPreview::class)
    @SuppressLint("InlinedApi")
    override fun onCreate() {
        super.onCreate()
        Timber.d("LiveLocationSharingService onCreate")
        bindings<LocationBindings>().inject(this)
        runCatchingExceptions {
            appForegroundStateService.updateIsSharingLiveLocation(true)
            coroutineScope = appCoroutineScope.childScope(coroutineDispatchers.computation, "LiveLocationSharingService")
            val notificationId = NotificationIdProvider.getForegroundServiceNotificationId(ForegroundServiceType.LIVE_LOCATION)
            Timber.d("LiveLocationSharingService starting foreground service with notificationId=$notificationId")
            ServiceCompat.startForeground(
                // service =
                this,
                // id =
                notificationId,
                // notification =
                notificationCreator.createNotification(),
                // foregroundServiceType =
                FOREGROUND_SERVICE_TYPE_LOCATION,
            )
            startLocationUpdatesListener()
            observeAndStopWhenNothingToShare()
        }.onFailure {
            Timber.e(it, "Failed to start live location sharing service")
            if (appForegroundStateService.isInForeground.value) {
                // The location cannot be provided, for instance because the permission is missing.
                onUnrecoverableError()
            } else {
                // The service is not allowed to start in background, for instance when the system restarts it after the process
                // has been killed. Keep the shares: they are still live on the server, and the engine starts the service again
                // once the app is in foreground.
                Timber.w("LiveLocationSharingService cannot start in background, keeping the shares")
            }
            stopSelf()
        }
    }

    /**
     * The system restarts the service after the process has been killed. Restore the shares, and stop if there is nothing to share.
     *
     * The service is only stopped if no start command has been received since [startId]: a share started meanwhile starts
     * the service again, and must not be stopped by this check.
     */
    private fun restoreAndStopIfNothingToShare(startId: Int) {
        // Use the application scope: the service may be destroyed before the restoration starts, for instance when it cannot
        // start in background, and the shares must still be restored.
        appCoroutineScope.launch {
            engine.restore()
            if (!engine.isSharing.value) {
                val isStopped = stopSelfResult(startId)
                Timber.d("LiveLocationSharingService nothing to share, stopping for startId=$startId: $isStopped")
            }
        }
    }

    /**
     * Stop the service once nothing is shared anymore. The engine does not stop the service itself: it could stop it before
     * startForeground has been called, which crashes the app. Here startForeground has been called.
     */
    private fun observeAndStopWhenNothingToShare() {
        engine.isSharing
            .filter { isSharing -> !isSharing }
            .onEach {
                // Until the first start command is received, nothing has been restored yet: let the start command check it.
                val startId = lastStartId
                if (startId != 0) restoreAndStopIfNothingToShare(startId)
            }
            .launchIn(coroutineScope)
    }

    /**
     * Stop all the shares, the location cannot be provided anymore.
     * Stopping the shares stops this service, so do not stop them from its scope. The provider may report the failure several
     * times: only stop the shares once at a time.
     */
    private fun onUnrecoverableError() {
        // Called from onCreate and from the location updates collector, check and launch atomically.
        synchronized(this) {
            if (unrecoverableErrorJob?.isActive == true) return
            unrecoverableErrorJob = appCoroutineScope.launch { engine.onUnrecoverableError() }
        }
    }

    // LocationEvent and LocationUnavailableReason are kept open by the library with internal subtypes, so else branches are required
    @Suppress("ElseCaseInsteadOfExhaustiveWhen")
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun startLocationUpdatesListener() {
        Timber.d("LiveLocationSharingService listening to location updates")
        val locationProvider = createLocationProvider(context = applicationContext)
        appPreferencesStore.getLiveLocationMinimumDistanceInMetersUpdateFlow()
            .flatMapLatest { minDistanceMeters ->
                val locationRequest = LocationRequest {
                    // High accuracy is required: with Balanced, some fused providers (e.g. microG) never enable
                    // the GPS, so no location update is received when no network location is available.
                    accuracy = LocationAccuracy.High
                    minimumInterval = UPDATE_INTERVAL_IN_SECOND.seconds
                    minimumDistance = minDistanceMeters.meters
                }
                locationProvider.updates(locationRequest)
            }
            .onEach { locationEvent ->
                when (locationEvent) {
                    is LocationEvent.Update -> {
                        val location = ApiLocation(
                            lat = locationEvent.measurement.position.latitude,
                            lon = locationEvent.measurement.position.longitude,
                            accuracy = locationEvent.measurement.horizontalAccuracy?.inMeters?.toFloat(),
                        )
                        engine.onLocationUpdate(location)
                    }
                    is LocationEvent.Unavailable -> {
                        when (locationEvent.reason) {
                            LocationUnavailableReason.ServicesDisabled,
                            LocationUnavailableReason.TemporarilyUnavailable -> Unit
                            LocationUnavailableReason.Unsupported,
                            LocationUnavailableReason.PermissionDenied,
                            // The provider has no classification for the failure, it is unexpected.
                            null -> onUnrecoverableError()
                            // Reasons added in a future library version: keep sharing rather than hard failing.
                            else -> Timber.w("Unhandled location unavailable reason: ${locationEvent.reason}")
                        }
                    }
                    else -> Timber.w("Unhandled location event: $locationEvent")
                }
            }
            .launchIn(coroutineScope)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Timber.d("LiveLocationSharingService onStartCommand startId=$startId")
        lastStartId = startId
        restoreAndStopIfNothingToShare(startId)
        return START_STICKY
    }

    override fun onDestroy() {
        Timber.d("LiveLocationSharingService onDestroy")
        if (::coroutineScope.isInitialized) {
            coroutineScope.cancel()
        }
        appForegroundStateService.updateIsSharingLiveLocation(false)
        super.onDestroy()
    }
}
