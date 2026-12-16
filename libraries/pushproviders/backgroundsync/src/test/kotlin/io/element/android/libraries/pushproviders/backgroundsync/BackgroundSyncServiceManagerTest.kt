/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.pushproviders.backgroundsync

import io.element.android.libraries.matrix.test.A_SESSION_ID
import io.element.android.libraries.matrix.test.A_SESSION_ID_2
import io.element.android.services.appnavstate.test.FakeAppForegroundStateService
import io.element.android.tests.testutils.lambda.lambdaRecorder
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test

class BackgroundSyncServiceManagerTest {
    @Test
    fun `when no session uses background sync, the service is stopped`() = runTest {
        val startService = lambdaRecorder<Unit> { }
        val stopService = lambdaRecorder<Unit> { }
        createManager(InMemoryBackgroundSyncStore(), startService::invoke, stopService::invoke).observe()
        runCurrent()
        startService.assertions().isNeverCalled()
        stopService.assertions().isCalledOnce()
    }

    @Test
    fun `the service runs while at least one session uses background sync`() = runTest {
        val store = InMemoryBackgroundSyncStore()
        val startService = lambdaRecorder<Unit> { }
        val stopService = lambdaRecorder<Unit> { }
        createManager(store, startService::invoke, stopService::invoke).observe()
        runCurrent()
        stopService.assertions().isCalledOnce()

        // A first session selects background sync: the service starts
        store.add(A_SESSION_ID)
        runCurrent()
        startService.assertions().isCalledOnce()

        // A second session selects it: nothing changes
        store.add(A_SESSION_ID_2)
        runCurrent()
        startService.assertions().isCalledOnce()

        // The first session switches to another provider: the service keeps running for the second one
        store.remove(A_SESSION_ID)
        runCurrent()
        stopService.assertions().isCalledOnce()

        // The last session switches to another provider: the service stops
        store.remove(A_SESSION_ID_2)
        runCurrent()
        stopService.assertions().isCalledExactly(2)
        startService.assertions().isCalledOnce()
    }

    @Test
    fun `observing several times has no effect`() = runTest {
        val startService = lambdaRecorder<Unit> { }
        val manager = createManager(InMemoryBackgroundSyncStore(setOf(A_SESSION_ID)), startService::invoke, {})
        manager.observe()
        manager.observe()
        runCurrent()
        startService.assertions().isCalledOnce()
    }

    @Test
    fun `the service is started again when the app comes to foreground`() = runTest {
        val appForegroundStateService = FakeAppForegroundStateService(initialForegroundValue = false)
        val startService = lambdaRecorder<Unit> { }
        createManager(InMemoryBackgroundSyncStore(setOf(A_SESSION_ID)), startService::invoke, {}, appForegroundStateService).observe()
        runCurrent()
        startService.assertions().isCalledOnce()

        appForegroundStateService.givenIsInForeground(true)
        runCurrent()
        startService.assertions().isCalledExactly(2)
    }

    @Test
    fun `startIfNeeded only starts the service when a session uses background sync`() = runTest {
        val store = InMemoryBackgroundSyncStore()
        val startService = lambdaRecorder<Unit> { }
        val manager = createManager(store, startService::invoke, {})
        manager.startIfNeeded()
        startService.assertions().isNeverCalled()
        store.add(A_SESSION_ID)
        manager.startIfNeeded()
        startService.assertions().isCalledOnce()
    }

    @Test
    fun `a failure to start the service is caught`() = runTest {
        val manager = createManager(
            store = InMemoryBackgroundSyncStore(setOf(A_SESSION_ID)),
            startService = { error("Not allowed from background") },
            stopService = {},
        )
        manager.startIfNeeded()
    }

    private fun TestScope.createManager(
        store: BackgroundSyncStore,
        startService: () -> Unit,
        stopService: () -> Unit,
        appForegroundStateService: FakeAppForegroundStateService = FakeAppForegroundStateService(initialForegroundValue = false),
    ) = BackgroundSyncServiceManager(
        backgroundSyncStore = store,
        appForegroundStateService = appForegroundStateService,
        appCoroutineScope = backgroundScope,
        startService = startService,
        stopService = stopService,
    )
}
