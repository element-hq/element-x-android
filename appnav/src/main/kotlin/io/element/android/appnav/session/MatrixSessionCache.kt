/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.appnav.session

import androidx.annotation.VisibleForTesting
import com.bumble.appyx.core.state.MutableSavedStateMap
import com.bumble.appyx.core.state.SavedStateMap
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.SingleIn
import io.element.android.features.migration.api.AppMigrationRunner
import io.element.android.libraries.androidutils.hash.hash
import io.element.android.libraries.matrix.api.MatrixClient
import io.element.android.libraries.matrix.api.MatrixClientProvider
import io.element.android.libraries.matrix.api.auth.MatrixAuthenticationService
import io.element.android.libraries.matrix.api.core.SessionId
import io.element.android.services.analytics.api.AnalyticsService
import io.element.android.services.analyticsproviders.api.AnalyticsUserData
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber
import java.util.concurrent.ConcurrentHashMap

private const val SAVE_INSTANCE_KEY = "io.element.android.x.di.MatrixClientsHolder.SaveInstanceKey"

/**
 * In-memory cache for logged in Matrix sessions.
 *
 * This component contains both the [MatrixClient] and the [SyncOrchestrator] for each session.
 */
@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
class MatrixSessionCache(
    private val authenticationService: MatrixAuthenticationService,
    private val syncOrchestratorFactory: SyncOrchestrator.Factory,
    private val analyticsService: AnalyticsService,
    private val appMigrationRunner: AppMigrationRunner,
) : MatrixClientProvider {
    private val sessionIdsToMatrixSession = ConcurrentHashMap<SessionId, InMemoryMatrixSession>()
    private val _matrixClients = MutableStateFlow<List<MatrixClient>>(emptyList())

    /**
     * The [MatrixClient]s currently in the cache.
     */
    val matrixClients: StateFlow<List<MatrixClient>> = _matrixClients.asStateFlow()
    private val restoreMutex = Mutex()

    init {
        authenticationService.listenToNewMatrixClients { matrixClient ->
            onNewMatrixClient(matrixClient)
        }
    }

    fun removeAll() {
        sessionIdsToMatrixSession.clear()
        updateMatrixClients()
    }

    fun remove(sessionId: SessionId) {
        sessionIdsToMatrixSession.remove(sessionId)
        updateMatrixClients()
    }

    override fun getOrNull(sessionId: SessionId): MatrixClient? {
        return sessionIdsToMatrixSession[sessionId]?.matrixClient
    }

    override suspend fun getOrRestore(sessionId: SessionId): Result<MatrixClient> {
        return restoreMutex.withLock {
            when (val cached = getOrNull(sessionId)) {
                null -> restore(sessionId)
                else -> Result.success(cached)
            }
        }
    }

    @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
    internal fun getSyncOrchestrator(sessionId: SessionId): SyncOrchestrator? {
        return sessionIdsToMatrixSession[sessionId]?.syncOrchestrator
    }

    @Suppress("UNCHECKED_CAST")
    suspend fun restoreWithSavedState(state: SavedStateMap?) {
        Timber.d("Restore state")
        if (state == null) {
            Timber.w("No need to restore saved state")
            return
        }
        val sessionIds = state[SAVE_INSTANCE_KEY] as? Array<SessionId>
        Timber.d("Restore matrix session keys = ${sessionIds?.map { it.value }}")
        if (sessionIds.isNullOrEmpty()) return
        // Not ideal but should only happens in case of process recreation. This ensure we restore all the active sessions before restoring the node graphs.
        // Some sessions may already have been restored, for instance by a background component, so only restore the missing ones.
        sessionIds.forEach { sessionId ->
            getOrRestore(sessionId)
        }
    }

    fun saveIntoSavedState(state: MutableSavedStateMap) {
        val sessionKeys = sessionIdsToMatrixSession.keys.toTypedArray()
        Timber.d("Save matrix session keys = ${sessionKeys.map { it.value }}")
        state[SAVE_INSTANCE_KEY] = sessionKeys
    }

    private suspend fun restore(sessionId: SessionId): Result<MatrixClient> {
        Timber.d("Restore matrix session: $sessionId")
        // The process may have been started without any Activity (for instance to handle a push), in this case the migrations
        // have not been applied yet. They must be applied before restoring any client, since they can for instance move the session files.
        appMigrationRunner.runPendingMigrations()
        return authenticationService.restoreSession(sessionId)
            .onSuccess { matrixClient ->
                // Add the current homeserver (hashed) to the extra info
                // This may not play well with multiple sessions, but it should work for now
                analyticsService.addIndexableData(AnalyticsUserData.HOMESERVER, matrixClient.userIdServerName().hash())

                // Add the new client to the in-memory cache
                onNewMatrixClient(matrixClient)
            }
            .onFailure {
                Timber.e(it, "Fail to restore session")
            }
    }

    private fun onNewMatrixClient(matrixClient: MatrixClient) {
        val syncOrchestrator = syncOrchestratorFactory.create(
            matrixClient = matrixClient,
            sessionCoroutineScope = matrixClient.sessionCoroutineScope,
        )
        sessionIdsToMatrixSession[matrixClient.sessionId] = InMemoryMatrixSession(
            matrixClient = matrixClient,
            syncOrchestrator = syncOrchestrator,
        )
        updateMatrixClients()
        syncOrchestrator.start()
    }

    private fun updateMatrixClients() {
        _matrixClients.value = sessionIdsToMatrixSession.values.map { it.matrixClient }
    }
}

private data class InMemoryMatrixSession(
    val matrixClient: MatrixClient,
    val syncOrchestrator: SyncOrchestrator,
)
