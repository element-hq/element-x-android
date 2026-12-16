/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.pushproviders.backgroundsync

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoSet
import io.element.android.libraries.matrix.api.MatrixClient
import io.element.android.libraries.matrix.api.core.SessionId
import io.element.android.libraries.pushproviders.api.Config
import io.element.android.libraries.pushproviders.api.Distributor
import io.element.android.libraries.pushproviders.api.PushProvider
import io.element.android.services.toolbox.api.strings.StringProvider
import timber.log.Timber

/**
 * A push provider which does not register any pusher on the homeserver: while at least one session uses it,
 * [BackgroundSyncService] keeps the app alive, and the sync of these sessions keeps running and delivers their notifications.
 */
@ContributesIntoSet(AppScope::class)
class BackgroundSyncPushProvider(
    private val stringProvider: StringProvider,
    private val backgroundSyncStore: BackgroundSyncStore,
) : PushProvider {
    override val index = BackgroundSyncConfig.INDEX
    override val name = BackgroundSyncConfig.NAME
    override val supportMultipleDistributors = false

    private val distributor by lazy {
        Distributor(
            value = BackgroundSyncConfig.DISTRIBUTOR_VALUE,
            name = stringProvider.getString(R.string.push_provider_background_sync_distributor_name_android).ifEmpty { "Background sync" },
        )
    }

    override fun getDistributors(): List<Distributor> = listOf(distributor)

    override suspend fun registerWith(matrixClient: MatrixClient, distributor: Distributor): Result<Unit> {
        Timber.d("Enabling background sync for ${matrixClient.sessionId}")
        backgroundSyncStore.add(matrixClient.sessionId)
        return Result.success(Unit)
    }

    override suspend fun getCurrentDistributorValue(sessionId: SessionId): String? {
        return getCurrentDistributor(sessionId)?.value
    }

    override suspend fun getCurrentDistributor(sessionId: SessionId): Distributor? {
        return distributor.takeIf { sessionId in backgroundSyncStore.sessionIds.value }
    }

    override suspend fun unregister(matrixClient: MatrixClient): Result<Unit> {
        Timber.d("Disabling background sync for ${matrixClient.sessionId}")
        backgroundSyncStore.remove(matrixClient.sessionId)
        return Result.success(Unit)
    }

    override suspend fun onSessionDeleted(sessionId: SessionId) {
        backgroundSyncStore.remove(sessionId)
    }

    /**
     * No pusher is registered, so there is no gateway to test.
     */
    override suspend fun getPushConfig(sessionId: SessionId): Config? = null

    override fun canRotateToken(): Boolean = false
}
