/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.pushproviders.firebase

import com.google.common.truth.Truth.assertThat
import io.element.android.libraries.matrix.test.AN_EXCEPTION
import io.element.android.tests.testutils.lambda.lambdaRecorder
import kotlinx.coroutines.test.runTest
import org.junit.Test

class DefaultFirebaseTroubleshooterTest {
    @Test
    fun `troubleshoot registers to Firebase when the installation id is not known`() = runTest {
        val registerLambda = lambdaRecorder<Result<Unit>> { Result.success(Unit) }
        val rotateLambda = lambdaRecorder<Result<Unit>> { Result.success(Unit) }
        val sut = createDefaultFirebaseTroubleshooter(
            firebaseStore = InMemoryFirebaseStore(installationId = null),
            registerFirebaseSession = FakeRegisterFirebaseSession(registerLambda),
            rotateFirebaseSession = FakeRotateFirebaseSession(rotateLambda),
        )
        val result = sut.troubleshoot()
        assertThat(result.isSuccess).isTrue()
        registerLambda.assertions().isCalledOnce()
        rotateLambda.assertions().isNeverCalled()
    }

    @Test
    fun `troubleshoot returns the registration failure when the installation id is not known`() = runTest {
        val sut = createDefaultFirebaseTroubleshooter(
            firebaseStore = InMemoryFirebaseStore(installationId = null),
            registerFirebaseSession = FakeRegisterFirebaseSession { Result.failure(AN_EXCEPTION) },
        )
        val result = sut.troubleshoot()
        assertThat(result.exceptionOrNull()).isEqualTo(AN_EXCEPTION)
    }

    @Test
    fun `troubleshoot rotates the Firebase session when the installation id is known`() = runTest {
        val registerLambda = lambdaRecorder<Result<Unit>> { Result.success(Unit) }
        val rotateLambda = lambdaRecorder<Result<Unit>> { Result.success(Unit) }
        val sut = createDefaultFirebaseTroubleshooter(
            firebaseStore = InMemoryFirebaseStore(installationId = "aToken"),
            registerFirebaseSession = FakeRegisterFirebaseSession(registerLambda),
            rotateFirebaseSession = FakeRotateFirebaseSession(rotateLambda),
        )
        val result = sut.troubleshoot()
        assertThat(result.isSuccess).isTrue()
        rotateLambda.assertions().isCalledOnce()
        registerLambda.assertions().isNeverCalled()
    }

    private fun createDefaultFirebaseTroubleshooter(
        firebaseStore: FirebaseStore = InMemoryFirebaseStore(),
        registerFirebaseSession: RegisterFirebaseSession = FakeRegisterFirebaseSession(),
        rotateFirebaseSession: RotateFirebaseSession = FakeRotateFirebaseSession(),
    ) = DefaultFirebaseTroubleshooter(
        firebaseStore = firebaseStore,
        registerFirebaseSession = registerFirebaseSession,
        rotateFirebaseSession = rotateFirebaseSession,
    )
}
