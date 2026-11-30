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
import kotlinx.coroutines.cancel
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
            stopIfNothingToShare()
        }.onFailure {
            Timber.e(it, "Failed to start live location sharing service")
            appCoroutineScope.launch { engine.onUnrecoverableError() }
            stopSelf()
        }
    }

    /**
     * The system restarts the service after the process has been killed. Restore the shares, and stop if there is nothing to share.
     */
    private fun stopIfNothingToShare() {
        coroutineScope.launch {
            engine.restore()
            if (!engine.isSharing.value) {
                Timber.d("LiveLocationSharingService nothing to share, stopping")
                stopSelf()
            }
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
                            null -> engine.onUnrecoverableError()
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
