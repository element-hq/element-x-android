/*
 * Copyright (c) 2025 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.impl.workmanager

import android.content.Context
import android.os.Build
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.binding
import io.element.android.libraries.di.annotations.ApplicationContext
import io.element.android.libraries.matrix.api.MatrixClientProvider
import io.element.android.libraries.matrix.api.core.SessionId
import io.element.android.libraries.workmanager.api.di.MetroWorkerFactory
import io.element.android.libraries.workmanager.api.di.WorkerKey
import io.element.android.services.analytics.api.AnalyticsService
import io.element.android.services.analytics.api.recordTransaction
import io.element.android.services.toolbox.api.sdk.BuildVersionSdkIntProvider
import timber.log.Timber

@AssistedInject
class VacuumDatabaseWorker(
    @Assisted params: WorkerParameters,
    @ApplicationContext private val context: Context,
    private val matrixClientProvider: MatrixClientProvider,
    private val analyticsService: AnalyticsService,
    private val buildVersionSdkIntProvider: BuildVersionSdkIntProvider,
) : CoroutineWorker(context, params) {
    companion object {
        const val SESSION_ID_PARAM = "session_id"
    }

    override suspend fun doWork(): Result {
        if (buildVersionSdkIntProvider.isAtLeast(Build.VERSION_CODES.CINNAMON_BUN)) {
            Timber.w(
                "Skipping database vacuuming on Android 17+, as this can cause the app to be killed by the system due to excessive memory usage. " +
                "See https://developer.android.com/about/versions/17/behavior-changes-all#app-memory-limits"
            )
            return Result.success()
        }

        Timber.d("Starting database vacuuming...")
        val sessionId = inputData.getString(SESSION_ID_PARAM)?.let(::SessionId) ?: return Result.failure()
        val client = matrixClientProvider.getOrRestore(sessionId).getOrNull() ?: return Result.failure()
        return analyticsService.recordTransaction("Vacuuming DBs", "vacuuming") { transaction ->
            client.performDatabaseVacuum()
                .fold(
                    onSuccess = {
                        Timber.d("Database vacuuming finished successfully")
                        Result.success()
                    },
                    onFailure = { error ->
                        transaction.attachError(error)
                        Timber.e(error, "Database vacuuming failed")
                        Result.failure()
                    }
                )
        }
    }

    @ContributesIntoMap(AppScope::class, binding = binding<MetroWorkerFactory.WorkerInstanceFactory<*>>())
    @WorkerKey(VacuumDatabaseWorker::class)
    @AssistedFactory
    interface Factory : MetroWorkerFactory.WorkerInstanceFactory<VacuumDatabaseWorker>
}
