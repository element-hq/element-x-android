/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.pushproviders.firebase

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import io.element.android.libraries.core.log.logger.LoggerTag
import timber.log.Timber

private val loggerTag = LoggerTag("FirebaseTroubleshooter", LoggerTag.PushLoggerTag)

interface FirebaseTroubleshooter {
    suspend fun troubleshoot(): Result<Unit>
}

/**
 * This class force retrieving and storage of the Firebase token.
 */
@ContributesBinding(AppScope::class)
class DefaultFirebaseTroubleshooter(
    private val firebaseStore: FirebaseStore,
    private val registerFirebaseSession: RegisterFirebaseSession,
    private val rotateFirebaseSession: RotateFirebaseSession,
) : FirebaseTroubleshooter {
    override suspend fun troubleshoot(): Result<Unit> {
        return if (firebaseStore.getInstallationId() == null) {
            // Nothing to rotate: unregistering first could fail and prevent the registration.
            // Registering always triggers VectorFirebaseMessagingService.onRegistered with the current installation id.
            Timber.tag(loggerTag.value).i("No Firebase installation id, registering to Firebase")
            registerFirebaseSession()
        } else {
            Timber.tag(loggerTag.value).i("Rotating the Firebase session")
            rotateFirebaseSession()
        }
    }
}
