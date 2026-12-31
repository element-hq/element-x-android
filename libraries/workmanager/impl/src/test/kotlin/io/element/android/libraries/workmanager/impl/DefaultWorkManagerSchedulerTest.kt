/*
 * Copyright (c) 2025 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.workmanager.impl

import android.content.Context
import androidx.concurrent.futures.CallbackToFutureAdapter
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkRequest
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.google.common.truth.Truth.assertThat
import io.element.android.libraries.matrix.api.core.SessionId
import io.element.android.libraries.sessionstorage.test.observer.FakeSessionObserver
import io.element.android.libraries.workmanager.api.WorkManagerRequestBuilder
import io.element.android.libraries.workmanager.api.WorkManagerRequestType
import io.element.android.libraries.workmanager.api.WorkManagerRequestWrapper
import io.element.android.libraries.workmanager.api.workManagerTag
import io.mockk.every
import io.mockk.mockk
import io.mockk.spyk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Test
import java.util.concurrent.Executors
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class DefaultWorkManagerSchedulerTest {
    @Test
    fun `starts observing sessions on init to remove work for logged out sessions`() = runTest {
        val sessionId = "@session1:matrix.org"
        val sessionObserver = FakeSessionObserver()

        val workManager = spyk<WorkManager>()

        DefaultWorkManagerScheduler(
            lazyWorkManager = lazy { workManager },
            sessionObserver = sessionObserver,
        )

        // We remove the session
        sessionObserver.onSessionDeleted(sessionId)

        runCurrent()

        // The session is now gone and work associated with the session is cancelled
        verify { workManager.cancelAllWorkByTag("notifications-$sessionId") }
    }

    @Test
    fun `submit builds the request and enqueues it`() = runTest {
        val workManager = spyk<WorkManager>()

        val scheduler = DefaultWorkManagerScheduler(
            lazyWorkManager = lazy { workManager },
            sessionObserver = FakeSessionObserver(),
        )

        scheduler.submit(FakeWorkManagerRequestBuilder())

        verify { workManager.enqueue(any<List<WorkRequest>>()) }
    }

    @Test
    fun `submit won't do anything if building the work request fails`() = runTest {
        val workManager = spyk<WorkManager>()

        val scheduler = DefaultWorkManagerScheduler(
            lazyWorkManager = lazy { workManager },
            sessionObserver = FakeSessionObserver(),
        )

        scheduler.submit(FakeWorkManagerRequestBuilder(result = Result.failure(IllegalStateException("Test error"))))

        verify(exactly = 0) { workManager.enqueue(any<List<WorkRequest>>()) }
    }

    @Test
    fun `cancel will cancel all pending work for a session id`() = runTest {
        val workManager = spyk<WorkManager>()

        val scheduler = DefaultWorkManagerScheduler(
            lazyWorkManager = lazy { workManager },
            sessionObserver = FakeSessionObserver(),
        )

        val sessionId = SessionId("@alice:matrix.org")
        val tagToRemove = workManagerTag(sessionId, WorkManagerRequestType.NOTIFICATION_SYNC)
        val mockSessionA = mockk<WorkRequest> {
            every { tags } returns setOf(tagToRemove)
        }
        scheduler.submit(FakeWorkManagerRequestBuilder(result = Result.success(listOf(WorkManagerRequestWrapper(mockSessionA)))))

        scheduler.cancel(sessionId)

        verify { workManager.cancelAllWorkByTag(tagToRemove) }
    }

    @Test
    fun `hasPendingWork returns true for unfinished non-periodic work and false for finished work`() = runTest {
        val sessionId = SessionId("@alice:matrix.org")
        val tag = workManagerTag(sessionId, WorkManagerRequestType.NOTIFICATION_SYNC)
        val enqueuedInfo = mockk<WorkInfo> {
            every { periodicityInfo } returns null
            every { state } returns WorkInfo.State.ENQUEUED
        }
        val succeededInfo = mockk<WorkInfo> {
            every { periodicityInfo } returns null
            every { state } returns WorkInfo.State.SUCCEEDED
        }
        val workManager = mockk<WorkManager>()
        every { workManager.getWorkInfosByTag(tag) } returnsMany listOf(
            CallbackToFutureAdapter.getFuture { it.set(listOf(enqueuedInfo)) },
            CallbackToFutureAdapter.getFuture { it.set(listOf(succeededInfo)) },
        )

        val scheduler = DefaultWorkManagerScheduler(
            lazyWorkManager = lazy { workManager },
            sessionObserver = FakeSessionObserver(),
        )

        assertThat(scheduler.hasPendingWork(sessionId, WorkManagerRequestType.NOTIFICATION_SYNC)).isTrue()
        assertThat(scheduler.hasPendingWork(sessionId, WorkManagerRequestType.NOTIFICATION_SYNC)).isFalse()
    }

    @Test
    fun `hasPendingWork returns true for active periodic work and false for cancelled periodic work`() = runTest {
        val sessionId = SessionId("@alice:matrix.org")
        val tag = workManagerTag(sessionId, WorkManagerRequestType.DB_VACUUM)
        val activePeriodicInfo = mockk<WorkInfo> {
            every { periodicityInfo } returns mockk()
            every { state } returns WorkInfo.State.ENQUEUED
        }
        val cancelledPeriodicInfo = mockk<WorkInfo> {
            every { periodicityInfo } returns mockk()
            every { state } returns WorkInfo.State.CANCELLED
        }
        val workManager = mockk<WorkManager>()
        every { workManager.getWorkInfosByTag(tag) } returnsMany listOf(
            CallbackToFutureAdapter.getFuture { it.set(listOf(activePeriodicInfo)) },
            CallbackToFutureAdapter.getFuture { it.set(listOf(cancelledPeriodicInfo)) },
        )

        val scheduler = DefaultWorkManagerScheduler(
            lazyWorkManager = lazy { workManager },
            sessionObserver = FakeSessionObserver(),
        )

        assertThat(scheduler.hasPendingWork(sessionId, WorkManagerRequestType.DB_VACUUM)).isTrue()
        assertThat(scheduler.hasPendingWork(sessionId, WorkManagerRequestType.DB_VACUUM)).isFalse()
    }

    @Test
    fun `hasPendingWork suspends without deadlocking when future completes on the same bounded dispatcher`(): Unit = runBlocking {
        val sessionId = SessionId("@alice:matrix.org")
        val tag = workManagerTag(sessionId, WorkManagerRequestType.NOTIFICATION_SYNC)
        val enqueuedInfo = mockk<WorkInfo> {
            every { periodicityInfo } returns null
            every { state } returns WorkInfo.State.ENQUEUED
        }
        val singleThreadExecutor = Executors.newSingleThreadExecutor()
        val boundedDispatcher = singleThreadExecutor.asCoroutineDispatcher()
        try {
            val completers = mutableListOf<CallbackToFutureAdapter.Completer<List<WorkInfo>>>()
            val workManager = mockk<WorkManager>()
            every { workManager.getWorkInfosByTag(tag) } answers {
                CallbackToFutureAdapter.getFuture { completer ->
                    completers.add(completer)
                    "pending-work-query"
                }
            }
            val scheduler = DefaultWorkManagerScheduler(
                lazyWorkManager = lazy { workManager },
                sessionObserver = FakeSessionObserver(),
            )

            // Both the concurrent hasPendingWork callers and the future completion share a single thread.
            // Blocking .get() would self-deadlock here; suspending .await() yields the thread cleanly.
            val results = withTimeout(5.seconds) {
                withContext(boundedDispatcher) {
                    val queries = List(8) {
                        async {
                            scheduler.hasPendingWork(sessionId, WorkManagerRequestType.NOTIFICATION_SYNC)
                        }
                    }
                    launch {
                        completers.forEach { it.set(listOf(enqueuedInfo)) }
                    }
                    queries.awaitAll()
                }
            }

            assertThat(results).containsExactlyElementsIn(List(8) { true })
        } finally {
            boundedDispatcher.close()
        }
    }
}

private val workRequest = OneTimeWorkRequest.Builder(FakeWorker::class.java).build()

private class FakeWorkManagerRequestBuilder(
    private val result: Result<List<WorkManagerRequestWrapper>> = Result.success(listOf(WorkManagerRequestWrapper(workRequest))),
) : WorkManagerRequestBuilder {
    override suspend fun build(): Result<List<WorkManagerRequestWrapper>> {
        return result
    }
}

internal class FakeWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result = Result.success()
}
