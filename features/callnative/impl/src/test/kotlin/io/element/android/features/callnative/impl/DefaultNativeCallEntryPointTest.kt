/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.callnative.impl

import android.Manifest
import android.app.Application
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import io.element.android.call.api.ElementCallConnection
import io.element.android.call.api.ElementCallSnapshot
import io.element.android.call.api.rtc.MatrixRtcCallIntent
import io.element.android.call.test.FakeElementCallController
import io.element.android.call.ui.ElementCallActivity
import io.element.android.features.call.api.CallData
import io.element.android.libraries.matrix.api.room.RoomInfo
import io.element.android.libraries.matrix.test.A_ROOM_ID
import io.element.android.libraries.matrix.test.A_SESSION_ID
import io.element.android.libraries.matrix.test.FakeMatrixClient
import io.element.android.libraries.matrix.test.FakeMatrixClientProvider
import io.element.android.libraries.matrix.test.room.FakeBaseRoom
import io.element.android.libraries.matrix.test.room.aRoomInfo
import io.element.android.tests.testutils.robolectric.RobolectricTest
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class DefaultNativeCallEntryPointTest : RobolectricTest() {
    @Test
    fun `starting a call answers the microphone permission the app already holds`() = runTest {
        grantMicrophonePermission()
        val controller = FakeElementCallController()
        val entryPoint = createEntryPoint(controller)

        entryPoint.startCall(A_CALL_DATA)
        runCurrent()

        assertThat(controller.startedCalls.map { it.roomId.value }).containsExactly(A_ROOM_ID.value)
        // The call screen normally answers this, but it is not composed when a call is answered from
        // a notification with the app in the background - and a call waiting on a permission nobody
        // is there to grant sits unanswered and refuses every later attempt.
        assertThat(controller.microphonePermissionAnswers).containsExactly(true)
    }

    @Test
    fun `a call the user placed opens on the call screen, not in the minimized bar`() = runTest {
        grantMicrophonePermission()
        val controller = FakeElementCallController()
        val entryPoint = createEntryPoint(controller)

        entryPoint.startCall(A_CALL_DATA)
        runCurrent()

        // A snapshot starts maximized, which is what the user asked for by pressing call. Saying
        // otherwise here is what a UI-less build had to do, and it would now dock a freshly placed
        // call into the bar.
        assertThat(controller.maximizedCalls).isEmpty()
    }

    @Test
    fun `the call still starts without the microphone permission, so the call screen can ask`() = runTest {
        shadowOf(RuntimeEnvironment.getApplication()).denyPermissions(Manifest.permission.RECORD_AUDIO)
        val controller = FakeElementCallController()
        val entryPoint = createEntryPoint(controller)

        entryPoint.startCall(A_CALL_DATA)
        runCurrent()

        assertThat(controller.startedCalls).hasSize(1)
        // Nothing to report, and nothing to report it from: only an Activity can ask, and the call
        // screen does exactly that once it appears.
        assertThat(controller.microphonePermissionAnswers).isEmpty()
    }

    @Test
    fun `nothing happens for a session that cannot be restored`() = runTest {
        grantMicrophonePermission()
        val controller = FakeElementCallController()
        val entryPoint = createEntryPoint(controller, sessionCanBeRestored = false)

        entryPoint.startCall(A_CALL_DATA)
        runCurrent()

        assertThat(controller.startedCalls).isEmpty()
    }

    @Test
    fun `the call screen opens once the controller has the call`() = runTest {
        grantMicrophonePermission()
        val controller = FakeElementCallController()
        val entryPoint = createEntryPoint(controller)

        entryPoint.startCall(A_CALL_DATA)
        runCurrent()
        // Opened before the call exists, the screen would find nothing to show and close at once.
        assertThat(shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity).isNull()

        controller.state.value = ElementCallSnapshot(
            callData = controller.startedCalls.single(),
            connection = ElementCallConnection.RequestingPermission,
        )
        runCurrent()

        val started = shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity
        assertThat(started?.component?.className).isEqualTo(ElementCallActivity::class.java.name)
    }

    @Test
    fun `the call screen does not open when the call never starts`() = runTest {
        grantMicrophonePermission()
        val controller = FakeElementCallController()
        val entryPoint = createEntryPoint(controller)

        entryPoint.startCall(A_CALL_DATA)
        advanceTimeBy(10.seconds)

        assertThat(shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity).isNull()
    }

    @Test
    fun `the call carries the user's choice of voice or video`() = runTest {
        grantMicrophonePermission()
        val controller = FakeElementCallController()
        val entryPoint = createEntryPoint(controller)

        entryPoint.startCall(A_CALL_DATA)
        entryPoint.startCall(A_CALL_DATA.copy(isAudioCall = false))
        runCurrent()

        assertThat(controller.startedCalls.map { it.intent }).containsExactly(MatrixRtcCallIntent.AUDIO, MatrixRtcCallIntent.VIDEO).inOrder()
    }

    @Test
    fun `a DM is said to be one, so it rings instead of opening on the lobby`() = runTest {
        grantMicrophonePermission()
        val controller = FakeElementCallController()
        val entryPoint = createEntryPoint(controller, roomInfo = aRoomInfo(isDm = true))

        entryPoint.startCall(A_CALL_DATA)
        runCurrent()

        assertThat(controller.startedCalls.single().isDm).isTrue()
    }

    @Test
    fun `a room that cannot be read is taken as a group`() = runTest {
        grantMicrophonePermission()
        val controller = FakeElementCallController()
        val entryPoint = createEntryPoint(controller, roomInfo = null)

        entryPoint.startCall(A_CALL_DATA)
        runCurrent()

        assertThat(controller.startedCalls.single().isDm).isFalse()
    }

    private fun grantMicrophonePermission() {
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.RECORD_AUDIO)
    }

    private fun TestScope.createEntryPoint(
        controller: FakeElementCallController,
        sessionCanBeRestored: Boolean = true,
        roomInfo: RoomInfo? = aRoomInfo(isDm = false),
    ) = DefaultNativeCallEntryPoint(
        context = InstrumentationRegistry.getInstrumentation().targetContext as Application,
        controllers = FakeElementCallControllers(controller.takeIf { sessionCanBeRestored }),
        appCoroutineScope = this,
        matrixClientProvider = FakeMatrixClientProvider {
            Result.success(
                FakeMatrixClient().apply {
                    roomInfo?.let { givenGetRoomResult(A_ROOM_ID, FakeBaseRoom(roomId = A_ROOM_ID, initialRoomInfo = it)) }
                }
            )
        },
    )

    private companion object {
        val A_CALL_DATA = CallData(sessionId = A_SESSION_ID, roomId = A_ROOM_ID, isAudioCall = true)
    }
}
