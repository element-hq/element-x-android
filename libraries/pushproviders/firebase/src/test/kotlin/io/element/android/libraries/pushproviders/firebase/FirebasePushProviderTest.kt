/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2024, 2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.pushproviders.firebase

import com.google.common.truth.Truth.assertThat
import io.element.android.libraries.matrix.api.MatrixClient
import io.element.android.libraries.matrix.test.AN_EXCEPTION
import io.element.android.libraries.matrix.test.A_SESSION_ID
import io.element.android.libraries.matrix.test.FakeMatrixClient
import io.element.android.libraries.push.test.FakePusherSubscriber
import io.element.android.libraries.pushproviders.api.Config
import io.element.android.libraries.pushproviders.api.Distributor
import io.element.android.libraries.pushproviders.api.PusherSubscriber
import io.element.android.tests.testutils.lambda.lambdaRecorder
import io.element.android.tests.testutils.lambda.value
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Test

class FirebasePushProviderTest {
    @Test
    fun `test index and name`() {
        val firebasePushProvider = createFirebasePushProvider()
        assertThat(firebasePushProvider.name).isEqualTo(FirebaseConfig.NAME)
        assertThat(firebasePushProvider.index).isEqualTo(FirebaseConfig.INDEX)
    }

    @Test
    fun `getDistributors return the unique distributor if available`() {
        val firebasePushProvider = createFirebasePushProvider(
            isPlayServiceAvailable = FakeIsPlayServiceAvailable(isAvailable = true)
        )
        val result = firebasePushProvider.getDistributors()
        assertThat(result).containsExactly(Distributor("Firebase", "Firebase"))
    }

    @Test
    fun `getDistributors return empty list if service is not available`() {
        val firebasePushProvider = createFirebasePushProvider(
            isPlayServiceAvailable = FakeIsPlayServiceAvailable(isAvailable = false)
        )
        val result = firebasePushProvider.getDistributors()
        assertThat(result).isEmpty()
    }

    @Test
    fun `getCurrentDistributor always returns the unique distributor`() = runTest {
        val firebasePushProvider = createFirebasePushProvider()
        val result = firebasePushProvider.getCurrentDistributor(A_SESSION_ID)
        assertThat(result).isEqualTo(Distributor("Firebase", "Firebase"))
    }

    @Test
    fun `register ok`() = runTest {
        val matrixClient = FakeMatrixClient()
        val registerPusherResultLambda = lambdaRecorder<MatrixClient, String, String, Result<Unit>> { _, _, _ -> Result.success(Unit) }
        val firebasePushProvider = createFirebasePushProvider(
            firebaseStore = InMemoryFirebaseStore(
                installationId = "aToken"
            ),
            pusherSubscriber = FakePusherSubscriber(
                registerPusherResult = registerPusherResultLambda
            )
        )
        val result = firebasePushProvider.registerWith(matrixClient, Distributor("value", "Name"))
        assertThat(result).isEqualTo(Result.success(Unit))
        registerPusherResultLambda.assertions()
            .isCalledOnce()
            .with(value(matrixClient), value("aToken"), value(A_FIREBASE_GATEWAY))
    }

    @Test
    fun `register ko no token, Firebase registration fails`() = runTest {
        val firebasePushProvider = createFirebasePushProvider(
            firebaseStore = InMemoryFirebaseStore(
                installationId = null
            ),
            registerFirebaseSession = FakeRegisterFirebaseSession { Result.failure(AN_EXCEPTION) },
            pusherSubscriber = FakePusherSubscriber(
                registerPusherResult = { _, _, _ -> Result.success(Unit) }
            )
        )
        val result = firebasePushProvider.registerWith(FakeMatrixClient(), Distributor("value", "Name"))
        assertThat(result.isFailure).isTrue()
    }

    @Test
    fun `register ko no token, Firebase does not deliver the installation id`() = runTest {
        val firebasePushProvider = createFirebasePushProvider(
            firebaseStore = InMemoryFirebaseStore(
                installationId = null
            ),
            registerFirebaseSession = FakeRegisterFirebaseSession { Result.success(Unit) },
            pusherSubscriber = FakePusherSubscriber(
                registerPusherResult = { _, _, _ -> Result.success(Unit) }
            )
        )
        val result = firebasePushProvider.registerWith(FakeMatrixClient(), Distributor("value", "Name"))
        assertThat(result.isFailure).isTrue()
    }

    @Test
    fun `register asks Firebase for the installation id when it is not known`() = runTest {
        val firebaseStore = InMemoryFirebaseStore(installationId = null)
        val registerFirebaseSessionLambda = lambdaRecorder<Result<Unit>> {
            // Firebase delivers the installation id through FirebaseMessagingService.onRegistered
            firebaseStore.storeInstallationId("aToken")
            Result.success(Unit)
        }
        val registerPusherResultLambda = lambdaRecorder<MatrixClient, String, String, Result<Unit>> { _, _, _ -> Result.success(Unit) }
        val matrixClient = FakeMatrixClient()
        val firebasePushProvider = createFirebasePushProvider(
            firebaseStore = firebaseStore,
            registerFirebaseSession = FakeRegisterFirebaseSession(registerFirebaseSessionLambda),
            pusherSubscriber = FakePusherSubscriber(
                registerPusherResult = registerPusherResultLambda
            )
        )
        val result = firebasePushProvider.registerWith(matrixClient, Distributor("value", "Name"))
        assertThat(result).isEqualTo(Result.success(Unit))
        registerFirebaseSessionLambda.assertions().isCalledOnce()
        registerPusherResultLambda.assertions()
            .isCalledOnce()
            .with(value(matrixClient), value("aToken"), value(A_FIREBASE_GATEWAY))
    }

    @Test
    fun `register ko no token, Firebase registration does not complete`() = runTest {
        val firebasePushProvider = createFirebasePushProvider(
            firebaseStore = InMemoryFirebaseStore(
                installationId = null
            ),
            registerFirebaseSession = { awaitCancellation() },
        )
        val result = firebasePushProvider.registerWith(FakeMatrixClient(), Distributor("value", "Name"))
        assertThat(result.isFailure).isTrue()
        assertThat(currentTime).isEqualTo(15_000)
    }

    @Test
    fun `concurrent registrations ask Firebase for the installation id only once`() = runTest {
        val firebaseStore = InMemoryFirebaseStore(installationId = null)
        var registerFirebaseSessionCount = 0
        val registerPusherResultLambda = lambdaRecorder<MatrixClient, String, String, Result<Unit>> { _, _, _ -> Result.success(Unit) }
        val firebasePushProvider = createFirebasePushProvider(
            firebaseStore = firebaseStore,
            registerFirebaseSession = {
                registerFirebaseSessionCount++
                delay(1_000)
                // Firebase delivers the installation id through FirebaseMessagingService.onRegistered
                firebaseStore.storeInstallationId("aToken")
                Result.success(Unit)
            },
            pusherSubscriber = FakePusherSubscriber(
                registerPusherResult = registerPusherResultLambda
            )
        )
        val results = List(3) {
            async { firebasePushProvider.registerWith(FakeMatrixClient(), Distributor("value", "Name")) }
        }.map { it.await() }
        assertThat(results).containsExactly(Result.success(Unit), Result.success(Unit), Result.success(Unit))
        assertThat(registerFirebaseSessionCount).isEqualTo(1)
        registerPusherResultLambda.assertions().isCalledExactly(3)
    }

    @Test
    fun `register ko error`() = runTest {
        val firebasePushProvider = createFirebasePushProvider(
            firebaseStore = InMemoryFirebaseStore(
                installationId = "aToken"
            ),
            pusherSubscriber = FakePusherSubscriber(
                registerPusherResult = { _, _, _ -> Result.failure(AN_EXCEPTION) }
            )
        )
        val result = firebasePushProvider.registerWith(FakeMatrixClient(), Distributor("value", "Name"))
        assertThat(result.isFailure).isTrue()
    }

    @Test
    fun `unregister ok`() = runTest {
        val matrixClient = FakeMatrixClient()
        val unregisterPusherResultLambda = lambdaRecorder<MatrixClient, String, String, Result<Unit>> { _, _, _ -> Result.success(Unit) }
        val firebasePushProvider = createFirebasePushProvider(
            firebaseStore = InMemoryFirebaseStore(
                installationId = "aToken"
            ),
            pusherSubscriber = FakePusherSubscriber(
                unregisterPusherResult = unregisterPusherResultLambda
            )
        )
        val result = firebasePushProvider.unregister(matrixClient)
        assertThat(result).isEqualTo(Result.success(Unit))
        unregisterPusherResultLambda.assertions()
            .isCalledOnce()
            .with(value(matrixClient), value("aToken"), value(A_FIREBASE_GATEWAY))
    }

    @Test
    fun `unregister no token - in this case, the error is ignored`() = runTest {
        val firebasePushProvider = createFirebasePushProvider(
            firebaseStore = InMemoryFirebaseStore(
                installationId = null
            ),
        )
        val result = firebasePushProvider.unregister(FakeMatrixClient())
        assertThat(result.isSuccess).isTrue()
    }

    @Test
    fun `unregister ko error`() = runTest {
        val firebasePushProvider = createFirebasePushProvider(
            firebaseStore = InMemoryFirebaseStore(
                installationId = "aToken"
            ),
            pusherSubscriber = FakePusherSubscriber(
                unregisterPusherResult = { _, _, _ -> Result.failure(AN_EXCEPTION) }
            )
        )
        val result = firebasePushProvider.unregister(FakeMatrixClient())
        assertThat(result.isFailure).isTrue()
    }

    @Test
    fun `getCurrentUserPushConfig no push ket`() = runTest {
        val firebasePushProvider = createFirebasePushProvider(
            firebaseStore = InMemoryFirebaseStore(
                installationId = null
            )
        )
        val result = firebasePushProvider.getPushConfig(A_SESSION_ID)
        assertThat(result).isNull()
    }

    @Test
    fun `getCurrentUserPushConfig ok`() = runTest {
        val firebasePushProvider = createFirebasePushProvider(
            firebaseStore = InMemoryFirebaseStore(
                installationId = "aToken"
            ),
        )
        val result = firebasePushProvider.getPushConfig(A_SESSION_ID)
        assertThat(result).isEqualTo(Config(A_FIREBASE_GATEWAY, "aToken"))
    }

    @Test
    fun `rotateToken invokes the FirebaseMessagingSessionRotator`() = runTest {
        val lambda = lambdaRecorder<Result<Unit>> { Result.success(Unit) }
        val firebasePushProvider = createFirebasePushProvider(
            rotateFirebaseSession = FakeRotateFirebaseSession(lambda),
        )
        firebasePushProvider.rotateToken()
        lambda.assertions().isCalledOnce()
    }

    @Test
    fun `canRotateToken should return true`() = runTest {
        val firebasePushProvider = createFirebasePushProvider()
        assertThat(firebasePushProvider.canRotateToken()).isTrue()
    }

    @Test
    fun `onSessionDeleted should be noop`() = runTest {
        val firebasePushProvider = createFirebasePushProvider()
        firebasePushProvider.onSessionDeleted(A_SESSION_ID)
    }

    private fun createFirebasePushProvider(
        firebaseStore: FirebaseStore = InMemoryFirebaseStore(),
        pusherSubscriber: PusherSubscriber = FakePusherSubscriber(),
        isPlayServiceAvailable: IsPlayServiceAvailable = FakeIsPlayServiceAvailable(false),
        rotateFirebaseSession: RotateFirebaseSession = FakeRotateFirebaseSession(),
        registerFirebaseSession: RegisterFirebaseSession = FakeRegisterFirebaseSession(),
        firebaseGatewayProvider: FirebaseGatewayProvider = FakeFirebaseGatewayProvider()
    ): FirebasePushProvider {
        return FirebasePushProvider(
            firebaseStore = firebaseStore,
            pusherSubscriber = pusherSubscriber,
            isPlayServiceAvailable = isPlayServiceAvailable,
            rotateFirebaseSession = rotateFirebaseSession,
            registerFirebaseSession = registerFirebaseSession,
            firebaseGatewayProvider = firebaseGatewayProvider,
        )
    }
}
