/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.pushproviders.firebase

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoSet
import dev.zacsweers.metro.SingleIn
import io.element.android.libraries.core.log.logger.LoggerTag
import io.element.android.libraries.matrix.api.MatrixClient
import io.element.android.libraries.matrix.api.core.SessionId
import io.element.android.libraries.pushproviders.api.Config
import io.element.android.libraries.pushproviders.api.Distributor
import io.element.android.libraries.pushproviders.api.PushProvider
import io.element.android.libraries.pushproviders.api.PusherSubscriber
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber
import kotlin.time.Duration.Companion.seconds

private val loggerTag = LoggerTag("FirebasePushProvider", LoggerTag.PushLoggerTag)

@SingleIn(AppScope::class)
@ContributesIntoSet(AppScope::class)
class FirebasePushProvider(
    private val firebaseStore: FirebaseStore,
    private val pusherSubscriber: PusherSubscriber,
    private val isPlayServiceAvailable: IsPlayServiceAvailable,
    private val rotateFirebaseSession: RotateFirebaseSession,
    private val registerFirebaseSession: RegisterFirebaseSession,
    private val firebaseGatewayProvider: FirebaseGatewayProvider,
) : PushProvider {
    override val index = FirebaseConfig.INDEX
    override val name = FirebaseConfig.NAME
    override val supportMultipleDistributors = false

    private val requestInstallationIdMutex = Mutex()

    override fun getDistributors(): List<Distributor> {
        return listOfNotNull(
            firebaseDistributor.takeIf { isPlayServiceAvailable.isAvailable() }
        )
    }

    override suspend fun registerWith(matrixClient: MatrixClient, distributor: Distributor): Result<Unit> {
        val pushKey = firebaseStore.getInstallationId() ?: requestInstallationId() ?: return Result.failure<Unit>(
            IllegalStateException(
                "Unable to register pusher, Firebase token is not known."
            )
        ).also {
            Timber.tag(loggerTag.value).w("Unable to register pusher, Firebase token is not known.")
        }
        return pusherSubscriber.registerPusher(
            matrixClient = matrixClient,
            pushKey = pushKey,
            gateway = firebaseGatewayProvider.getFirebaseGateway(),
        )
    }

    /**
     * Firebase only delivers the installation id through [VectorFirebaseMessagingService.onRegistered].
     * If that callback was missed, nothing would ever store it, so ask Firebase to register again:
     * [RegisterFirebaseSession] always triggers [VectorFirebaseMessagingService.onRegistered] with the current installation id.
     *
     * Only one request is done at a time: when several sessions need the installation id, the first one asks Firebase
     * and the others get the stored installation id, so Firebase is asked only once.
     */
    private suspend fun requestInstallationId(): String? = requestInstallationIdMutex.withLock {
        // The installation id may have been received while waiting for the lock
        firebaseStore.getInstallationId()?.let { return@withLock it }
        Timber.tag(loggerTag.value).w("Firebase installation id is not known, requesting it")
        // The timeout covers both the registration and the reception of the installation id
        withTimeoutOrNull(INSTALLATION_ID_TIMEOUT) {
            registerFirebaseSession().fold(
                onSuccess = { firebaseStore.fcmInstallationIdFlow().filterNotNull().firstOrNull() },
                onFailure = { null },
            )
        }.also { installationId ->
            if (installationId == null) {
                Timber.tag(loggerTag.value).w("Unable to get the Firebase installation id")
            }
        }
    }

    override suspend fun getCurrentDistributorValue(sessionId: SessionId): String = firebaseDistributor.value

    override suspend fun getCurrentDistributor(sessionId: SessionId) = firebaseDistributor

    override suspend fun unregister(matrixClient: MatrixClient): Result<Unit> {
        val pushKey = firebaseStore.getInstallationId()
        return if (pushKey == null) {
            Timber.tag(loggerTag.value).w("Unable to unregister pusher, Firebase token is not known.")
            Result.success(Unit)
        } else {
            pusherSubscriber.unregisterPusher(matrixClient, pushKey, firebaseGatewayProvider.getFirebaseGateway())
        }
    }

    /**
     * Nothing to clean up here.
     */
    override suspend fun onSessionDeleted(sessionId: SessionId) = Unit

    override suspend fun getPushConfig(sessionId: SessionId): Config? {
        return firebaseStore.getInstallationId()?.let { fcmToken ->
            Config(
                url = firebaseGatewayProvider.getFirebaseGateway(),
                pushKey = fcmToken
            )
        }
    }

    override fun canRotateToken(): Boolean = true

    override suspend fun rotateToken(): Result<Unit> {
        return rotateFirebaseSession()
    }

    companion object {
        private val INSTALLATION_ID_TIMEOUT = 15.seconds
        private val firebaseDistributor = Distributor("Firebase", "Firebase")
    }
}
