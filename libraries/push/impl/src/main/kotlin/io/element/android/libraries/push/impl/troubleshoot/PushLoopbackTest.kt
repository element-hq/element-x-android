/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2024, 2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.push.impl.troubleshoot

import dev.zacsweers.metro.ContributesIntoSet
import io.element.android.libraries.core.log.logger.LoggerTag
import io.element.android.libraries.di.SessionScope
import io.element.android.libraries.matrix.api.core.SessionId
import io.element.android.libraries.push.api.PushService
import io.element.android.libraries.push.api.gateway.PushGatewayFailure
import io.element.android.libraries.push.impl.R
import io.element.android.libraries.troubleshoot.api.test.NotificationTroubleshootNavigator
import io.element.android.libraries.troubleshoot.api.test.NotificationTroubleshootTest
import io.element.android.libraries.troubleshoot.api.test.NotificationTroubleshootTestDelegate
import io.element.android.libraries.troubleshoot.api.test.NotificationTroubleshootTestState
import io.element.android.services.toolbox.api.strings.StringProvider
import io.element.android.services.toolbox.api.systemclock.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import timber.log.Timber
import kotlin.time.Duration.Companion.seconds

private val loggerTag = LoggerTag("PushLoopbackTest", LoggerTag.PushLoggerTag)

@ContributesIntoSet(SessionScope::class)
class PushLoopbackTest(
    private val sessionId: SessionId,
    private val pushService: PushService,
    private val diagnosticPushHandler: DiagnosticPushHandler,
    private val clock: SystemClock,
    private val stringProvider: StringProvider,
) : NotificationTroubleshootTest {
    override val order = 500
    private val delegate = NotificationTroubleshootTestDelegate(
        defaultName = stringProvider.getString(R.string.troubleshoot_notifications_test_push_loop_back_title),
        defaultDescription = stringProvider.getString(R.string.troubleshoot_notifications_test_push_loop_back_description),
    )
    override val state: StateFlow<NotificationTroubleshootTestState> = delegate.state

    override suspend fun run(coroutineScope: CoroutineScope) {
        delegate.start()
        val startTime = clock.epochMillis()
        val completable = CompletableDeferred<Long>()
        val job = coroutineScope.launch {
            diagnosticPushHandler.state.first()
            completable.complete(clock.epochMillis() - startTime)
        }
        val testPushResult = try {
            pushService.testPush(sessionId)
        } catch (e: PushGatewayFailure.PusherRejected) {
            Timber.tag(loggerTag.value).w(e, "Test push failed: pusher rejected")
            val hasQuickFix = pushService.getCurrentPushProvider(sessionId)?.canRotateToken() == true
            delegate.updateState(
                description = stringProvider.getString(R.string.troubleshoot_notifications_test_push_loop_back_failure_1),
                status = NotificationTroubleshootTestState.Status.Failure(hasQuickFix = hasQuickFix)
            )
            job.cancel()
            return
        } catch (e: PushGatewayFailure.RateLimited) {
            Timber.tag(loggerTag.value).w(e, "Test push failed: rate limited")
            delegate.updateState(
                description = stringProvider.getString(R.string.troubleshoot_notifications_test_push_loop_back_failure_rate_limit),
                status = NotificationTroubleshootTestState.Status.Failure()
            )
            job.cancel()
            return
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.tag(loggerTag.value).e(e, "Failed to test push")
            delegate.updateState(
                description = stringProvider.getString(R.string.troubleshoot_notifications_test_push_loop_back_failure_2, e.message),
                status = NotificationTroubleshootTestState.Status.Failure()
            )
            job.cancel()
            return
        }
        if (!testPushResult) {
            Timber.tag(loggerTag.value).w("Cannot test push: no current push provider or no push config")
            delegate.updateState(
                description = stringProvider.getString(R.string.troubleshoot_notifications_test_push_loop_back_failure_3),
                status = NotificationTroubleshootTestState.Status.Failure()
            )
            job.cancel()
            return
        }
        // The TimeoutCancellationException thrown by withTimeout is expected to be caught here.
        @Suppress("RunCatchingNotAllowed", "SuspendFunSwallowedCancellation")
        runCatching {
            withTimeout(10.seconds) {
                completable.await()
            }
        }.fold(
            onSuccess = { duration ->
                Timber.tag(loggerTag.value).i("Push loop back received in $duration ms")
                delegate.updateState(
                    description = stringProvider.getString(R.string.troubleshoot_notifications_test_push_loop_back_success, duration),
                    status = NotificationTroubleshootTestState.Status.Success
                )
            },
            onFailure = {
                Timber.tag(loggerTag.value).w(it, "Push loop back not received")
                job.cancel()
                delegate.updateState(
                    description = stringProvider.getString(R.string.troubleshoot_notifications_test_push_loop_back_failure_4),
                    status = NotificationTroubleshootTestState.Status.Failure()
                )
            }
        )
    }

    override suspend fun quickFix(
        coroutineScope: CoroutineScope,
        navigator: NotificationTroubleshootNavigator,
    ) {
        delegate.start()
        val pushProvider = pushService.getCurrentPushProvider(sessionId)
        if (pushProvider == null) {
            Timber.tag(loggerTag.value).w("Quick fix: no current push provider, cannot rotate the token")
        } else {
            pushProvider.rotateToken()
                .onSuccess { Timber.tag(loggerTag.value).i("Quick fix: token rotated for ${pushProvider.name}") }
                .onFailure { Timber.tag(loggerTag.value).e(it, "Quick fix: failed to rotate the token for ${pushProvider.name}") }
        }
        run(coroutineScope)
    }

    override suspend fun reset() = delegate.reset()
}
