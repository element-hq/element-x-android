/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.appnav.session

import com.bumble.appyx.core.state.MutableSavedStateMapImpl
import com.google.common.truth.Truth.assertThat
import io.element.android.features.migration.api.AppMigrationRunner
import io.element.android.features.migration.test.FakeAppMigrationRunner
import io.element.android.features.networkmonitor.test.FakeNetworkMonitor
import io.element.android.libraries.matrix.api.MatrixClient
import io.element.android.libraries.matrix.test.A_SESSION_ID
import io.element.android.libraries.matrix.test.A_SESSION_ID_2
import io.element.android.libraries.matrix.test.FakeMatrixClient
import io.element.android.libraries.matrix.test.auth.FakeMatrixAuthenticationService
import io.element.android.services.analytics.test.FakeAnalyticsService
import io.element.android.services.appnavstate.test.FakeAppForegroundStateService
import io.element.android.tests.testutils.testCoroutineDispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MatrixSessionCacheTest {
    @Test
    fun `test getOrNull`() = runTest {
        val matrixSessionCache = createMatrixSessionCache()
        assertThat(matrixSessionCache.getOrNull(A_SESSION_ID)).isNull()
    }

    @Test
    fun `test getSyncOrchestratorOrNull`() = runTest {
        val fakeAuthenticationService = FakeMatrixAuthenticationService()
        val matrixSessionCache = createMatrixSessionCache(fakeAuthenticationService)

        // With no matrix client there is no sync orchestrator
        assertThat(matrixSessionCache.getOrNull(A_SESSION_ID)).isNull()
        assertThat(matrixSessionCache.getSyncOrchestrator(A_SESSION_ID)).isNull()

        // But as soon as we receive a client, we can get the sync orchestrator
        val fakeMatrixClient = FakeMatrixClient(sessionCoroutineScope = backgroundScope, userIdServerNameLambda = { A_SESSION_ID.value })
        fakeAuthenticationService.givenMatrixClient(fakeMatrixClient)
        assertThat(matrixSessionCache.getOrRestore(A_SESSION_ID).getOrNull()).isEqualTo(fakeMatrixClient)
        assertThat(matrixSessionCache.getSyncOrchestrator(A_SESSION_ID)).isNotNull()
    }

    @Test
    fun `test getOrRestore`() = runTest {
        val fakeAuthenticationService = FakeMatrixAuthenticationService()
        val matrixSessionCache = createMatrixSessionCache(fakeAuthenticationService)
        val fakeMatrixClient = FakeMatrixClient(sessionCoroutineScope = backgroundScope, userIdServerNameLambda = { A_SESSION_ID.value })
        fakeAuthenticationService.givenMatrixClient(fakeMatrixClient)
        assertThat(matrixSessionCache.getOrNull(A_SESSION_ID)).isNull()
        assertThat(matrixSessionCache.getOrRestore(A_SESSION_ID).getOrNull()).isEqualTo(fakeMatrixClient)
        // Do it again to hit the cache
        assertThat(matrixSessionCache.getOrRestore(A_SESSION_ID).getOrNull()).isEqualTo(fakeMatrixClient)
        assertThat(matrixSessionCache.getOrNull(A_SESSION_ID)).isEqualTo(fakeMatrixClient)
    }

    @Test
    fun `getOrRestore runs the pending migrations before restoring the client`() = runTest {
        val events = mutableListOf<String>()
        val fakeMatrixClient = FakeMatrixClient(sessionCoroutineScope = backgroundScope, userIdServerNameLambda = { A_SESSION_ID.value })
        val fakeAuthenticationService = FakeMatrixAuthenticationService(
            matrixClientResult = {
                events.add("restore")
                Result.success(fakeMatrixClient)
            }
        )
        val matrixSessionCache = createMatrixSessionCache(
            authenticationService = fakeAuthenticationService,
            appMigrationRunner = FakeAppMigrationRunner(runPendingMigrationsResult = { events.add("migrations") }),
        )

        assertThat(matrixSessionCache.getOrRestore(A_SESSION_ID).getOrNull()).isEqualTo(fakeMatrixClient)

        assertThat(events).containsExactly("migrations", "restore").inOrder()
    }

    @Test
    fun `test remove`() = runTest {
        val fakeAuthenticationService = FakeMatrixAuthenticationService()
        val matrixSessionCache = createMatrixSessionCache(fakeAuthenticationService)
        val fakeMatrixClient = FakeMatrixClient(sessionCoroutineScope = backgroundScope, userIdServerNameLambda = { A_SESSION_ID.value })
        fakeAuthenticationService.givenMatrixClient(fakeMatrixClient)
        assertThat(matrixSessionCache.getOrRestore(A_SESSION_ID).getOrNull()).isEqualTo(fakeMatrixClient)
        assertThat(matrixSessionCache.getOrNull(A_SESSION_ID)).isEqualTo(fakeMatrixClient)
        assertThat(matrixSessionCache.matrixClients.value).containsExactly(fakeMatrixClient)
        // Remove
        matrixSessionCache.remove(A_SESSION_ID)
        assertThat(matrixSessionCache.getOrNull(A_SESSION_ID)).isNull()
        assertThat(matrixSessionCache.matrixClients.value).isEmpty()
    }

    @Test
    fun `test remove all`() = runTest {
        val fakeAuthenticationService = FakeMatrixAuthenticationService()
        val matrixSessionCache = createMatrixSessionCache(fakeAuthenticationService)
        val fakeMatrixClient = FakeMatrixClient(sessionCoroutineScope = backgroundScope, userIdServerNameLambda = { A_SESSION_ID.value })
        fakeAuthenticationService.givenMatrixClient(fakeMatrixClient)
        assertThat(matrixSessionCache.getOrRestore(A_SESSION_ID).getOrNull()).isEqualTo(fakeMatrixClient)
        assertThat(matrixSessionCache.getOrNull(A_SESSION_ID)).isEqualTo(fakeMatrixClient)
        assertThat(matrixSessionCache.matrixClients.value).containsExactly(fakeMatrixClient)
        // Remove all
        matrixSessionCache.removeAll()
        assertThat(matrixSessionCache.getOrNull(A_SESSION_ID)).isNull()
        assertThat(matrixSessionCache.matrixClients.value).isEmpty()
    }

    @Test
    fun `test save and restore`() = runTest {
        val fakeAuthenticationService = FakeMatrixAuthenticationService()
        val matrixSessionCache = createMatrixSessionCache(fakeAuthenticationService)
        val fakeMatrixClient = FakeMatrixClient(sessionCoroutineScope = backgroundScope, userIdServerNameLambda = { A_SESSION_ID.value })
        fakeAuthenticationService.givenMatrixClient(fakeMatrixClient)
        matrixSessionCache.getOrRestore(A_SESSION_ID)
        val savedStateMap = MutableSavedStateMapImpl { true }
        matrixSessionCache.saveIntoSavedState(savedStateMap)
        assertThat(savedStateMap.size).isEqualTo(1)
        // Test Restore with non-empty map
        matrixSessionCache.restoreWithSavedState(savedStateMap)
        // Empty the map
        matrixSessionCache.removeAll()
        assertThat(matrixSessionCache.getOrNull(A_SESSION_ID)).isNull()
        // Restore again
        matrixSessionCache.restoreWithSavedState(savedStateMap)
        assertThat(matrixSessionCache.getOrNull(A_SESSION_ID)).isEqualTo(fakeMatrixClient)
    }

    @Test
    fun `restore with saved state restores the missing sessions when another one is already restored`() = runTest {
        val clientA = FakeMatrixClient(sessionId = A_SESSION_ID, sessionCoroutineScope = backgroundScope, userIdServerNameLambda = { "a" })
        val clientB = FakeMatrixClient(sessionId = A_SESSION_ID_2, sessionCoroutineScope = backgroundScope, userIdServerNameLambda = { "b" })
        val clients = mapOf(A_SESSION_ID to clientA, A_SESSION_ID_2 to clientB)
        val fakeAuthenticationService = FakeMatrixAuthenticationService(
            matrixClientResult = { sessionId -> Result.success(clients.getValue(sessionId)) },
        )
        val matrixSessionCache = createMatrixSessionCache(fakeAuthenticationService)
        val savedStateMap = MutableSavedStateMapImpl { true }
        matrixSessionCache.getOrRestore(A_SESSION_ID)
        matrixSessionCache.getOrRestore(A_SESSION_ID_2)
        matrixSessionCache.saveIntoSavedState(savedStateMap)
        matrixSessionCache.removeAll()
        // A session is restored before the saved state, for instance by a background component.
        matrixSessionCache.getOrRestore(A_SESSION_ID_2)

        matrixSessionCache.restoreWithSavedState(savedStateMap)

        assertThat(matrixSessionCache.getOrNull(A_SESSION_ID)).isEqualTo(clientA)
        assertThat(matrixSessionCache.getOrNull(A_SESSION_ID_2)).isEqualTo(clientB)
    }

    @Test
    fun `test AuthenticationService listenToNewMatrixClients emits a Client value and we save it`() = runTest {
        val fakeAuthenticationService = FakeMatrixAuthenticationService()
        val matrixSessionCache = createMatrixSessionCache(fakeAuthenticationService, createSyncOrchestratorFactory())
        assertThat(matrixSessionCache.getOrNull(A_SESSION_ID)).isNull()

        val loginSucceeded = fakeAuthenticationService.login("user", "pass")

        assertThat(loginSucceeded.isSuccess).isTrue()

        runCurrent()

        assertThat(matrixSessionCache.getOrNull(A_SESSION_ID)).isNotNull()
    }

    private fun TestScope.createMatrixSessionCache(
        authenticationService: FakeMatrixAuthenticationService = FakeMatrixAuthenticationService(),
        syncOrchestratorFactory: SyncOrchestrator.Factory = createSyncOrchestratorFactory(),
        analyticsService: FakeAnalyticsService = FakeAnalyticsService(),
        appMigrationRunner: AppMigrationRunner = FakeAppMigrationRunner(),
    ) = MatrixSessionCache(
        authenticationService = authenticationService,
        syncOrchestratorFactory = syncOrchestratorFactory,
        analyticsService = analyticsService,
        appMigrationRunner = appMigrationRunner,
    )

    private fun TestScope.createSyncOrchestratorFactory(): SyncOrchestrator.Factory {
        val dispatchers = testCoroutineDispatchers()

        return object : SyncOrchestrator.Factory {
            override fun create(
                matrixClient: MatrixClient,
                sessionCoroutineScope: CoroutineScope,
            ): SyncOrchestrator {
                return SyncOrchestrator(
                    matrixClient = matrixClient,
                    sessionCoroutineScope = sessionCoroutineScope,
                    appForegroundStateService = FakeAppForegroundStateService(),
                    networkMonitor = FakeNetworkMonitor(),
                    dispatchers = dispatchers,
                    analyticsService = FakeAnalyticsService(),
                )
            }
        }
    }
}
