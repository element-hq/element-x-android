/*
 * Copyright (c) 2025 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.roomdetailsedit.impl

import android.net.Uri
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import app.cash.turbine.ReceiveTurbine
import com.google.common.truth.Truth.assertThat
import io.element.android.libraries.androidutils.file.OutgoingFiles
import io.element.android.libraries.androidutils.file.TemporaryUriDeleter
import io.element.android.libraries.architecture.AsyncAction
import io.element.android.libraries.core.mimetype.MimeTypes
import io.element.android.libraries.matrix.api.room.JoinedRoom
import io.element.android.libraries.matrix.api.room.StateEventType
import io.element.android.libraries.matrix.test.AN_AVATAR_URL
import io.element.android.libraries.matrix.test.A_ROOM_NAME
import io.element.android.libraries.matrix.test.A_ROOM_RAW_NAME
import io.element.android.libraries.matrix.test.A_ROOM_TOPIC
import io.element.android.libraries.matrix.test.room.FakeBaseRoom
import io.element.android.libraries.matrix.test.room.FakeJoinedRoom
import io.element.android.libraries.matrix.test.room.aRoomInfo
import io.element.android.libraries.matrix.test.room.powerlevels.FakeRoomPermissions
import io.element.android.libraries.matrix.ui.media.AvatarAction
import io.element.android.libraries.mediapickers.test.FakePickerProvider
import io.element.android.libraries.mediaupload.api.MediaUploadInfo
import io.element.android.libraries.mediaupload.test.FakeMediaOptimizationConfigProvider
import io.element.android.libraries.mediaupload.test.FakeMediaPreProcessor
import io.element.android.libraries.permissions.api.PermissionsPresenter
import io.element.android.libraries.permissions.test.FakePermissionsPresenter
import io.element.android.libraries.permissions.test.FakePermissionsPresenterFactory
import io.element.android.tests.testutils.WarmUpRule
import io.element.android.tests.testutils.fake.FakeTemporaryUriDeleter
import io.element.android.tests.testutils.lambda.lambdaError
import io.element.android.tests.testutils.lambda.lambdaRecorder
import io.element.android.tests.testutils.lambda.matching
import io.element.android.tests.testutils.lambda.value
import io.element.android.tests.testutils.test
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@ExperimentalCoroutinesApi
class RoomDetailsEditPresenterTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @get:Rule
    val warmUpRule = WarmUpRule()

    private lateinit var fakePickerProvider: FakePickerProvider
    private lateinit var fakeMediaPreProcessor: FakeMediaPreProcessor

    private val roomAvatarUri: Uri = mockk()
    private val anotherAvatarUri: Uri = mockk()

    private val fakeFileContents = ByteArray(2)

    @Before
    fun setup() {
        fakePickerProvider = FakePickerProvider()
        fakeMediaPreProcessor = FakeMediaPreProcessor()
        mockkStatic(Uri::class)

        every { Uri.parse(AN_AVATAR_URL) } returns roomAvatarUri
        every { roomAvatarUri.toString() } returns AN_AVATAR_URL
        every { Uri.parse(ANOTHER_AVATAR_URL) } returns anotherAvatarUri
        every { anotherAvatarUri.toString() } returns ANOTHER_AVATAR_URL
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    private fun createRoomDetailsEditPresenter(
        room: JoinedRoom,
        permissionsPresenter: PermissionsPresenter = FakePermissionsPresenter(),
        temporaryUriDeleter: TemporaryUriDeleter = FakeTemporaryUriDeleter {},
        outgoingFiles: OutgoingFiles = OutgoingFiles(temporaryFolder.root),
        mediaOptimizationConfigProvider: FakeMediaOptimizationConfigProvider = FakeMediaOptimizationConfigProvider(),
    ): RoomDetailsEditPresenter {
        return RoomDetailsEditPresenter(
            room = room,
            mediaPickerProvider = fakePickerProvider,
            mediaPreProcessor = fakeMediaPreProcessor,
            permissionsPresenterFactory = FakePermissionsPresenterFactory(permissionsPresenter),
            temporaryUriDeleter = temporaryUriDeleter,
            outgoingFiles = outgoingFiles,
            mediaOptimizationConfigProvider = mediaOptimizationConfigProvider,
        )
    }

    @Test
    fun `present - initial state is created from room info`() = runTest {
        val room = aJoinedRoom(
            avatarUrl = AN_AVATAR_URL,
            displayName = A_ROOM_NAME,
            rawName = A_ROOM_RAW_NAME,
        )
        val deleteCallback = lambdaRecorder<Uri?, Unit> {}
        val presenter = createRoomDetailsEditPresenter(
            room = room,
            temporaryUriDeleter = FakeTemporaryUriDeleter(deleteCallback),
        )
        presenter.test {
            val initialState = awaitFirstItem()
            assertThat(initialState.roomId).isEqualTo(room.roomId)
            assertThat(initialState.roomRawName.text.toString()).isEqualTo(A_ROOM_RAW_NAME)
            assertThat(initialState.roomAvatarUrl).isEqualTo(AN_AVATAR_URL)
            assertThat(initialState.roomTopic.text.toString()).isEqualTo(room.info().topic.orEmpty())
            assertThat(initialState.avatarActions).containsExactly(
                AvatarAction.ChoosePhoto,
                AvatarAction.TakePhoto,
                AvatarAction.Remove
            )
            assertThat(initialState.saveButtonEnabled).isFalse()
            assertThat(initialState.saveAction).isInstanceOf(AsyncAction.Uninitialized::class.java)
        }
    }

    // Only the event types used by the test are expected, any other type is an error
    @Test
    @Suppress("ElseCaseInsteadOfExhaustiveWhen")
    fun `present - sets canChangeName if user has permission`() = runTest {
        val room = aJoinedRoom(
            canSendState = { stateEventType ->
                when (stateEventType) {
                    StateEventType.RoomName -> true
                    StateEventType.RoomAvatar -> false
                    StateEventType.RoomTopic -> false
                    else -> lambdaError()
                }
            }
        )
        val deleteCallback = lambdaRecorder<Uri?, Unit> {}
        val presenter = createRoomDetailsEditPresenter(
            room = room,
            temporaryUriDeleter = FakeTemporaryUriDeleter(deleteCallback),
        )
        presenter.test {
            // Initially false
            val initialState = awaitItem()
            assertThat(initialState.canChangeName).isFalse()
            assertThat(initialState.canChangeAvatar).isFalse()
            assertThat(initialState.canChangeTopic).isFalse()
            // When the asynchronous check completes, the single field we can edit is true
            val settledState = awaitItem()
            assertThat(settledState.canChangeName).isTrue()
            assertThat(settledState.canChangeAvatar).isFalse()
            assertThat(settledState.canChangeTopic).isFalse()
            deleteCallback.assertions().isCalledOnce().with(value(null))
        }
    }

    // Only the event types used by the test are expected, any other type is an error
    @Test
    @Suppress("ElseCaseInsteadOfExhaustiveWhen")
    fun `present - sets canChangeAvatar if user has permission`() = runTest {
        val room = aJoinedRoom(
            avatarUrl = AN_AVATAR_URL,
            canSendState = { stateEventType ->
                when (stateEventType) {
                    StateEventType.RoomName -> false
                    StateEventType.RoomAvatar -> true
                    StateEventType.RoomTopic -> false
                    else -> lambdaError()
                }
            }
        )
        val deleteCallback = lambdaRecorder<Uri?, Unit> {}
        val presenter = createRoomDetailsEditPresenter(
            room = room,
            temporaryUriDeleter = FakeTemporaryUriDeleter(deleteCallback),
        )
        presenter.test {
            // Initially false
            val initialState = awaitItem()
            assertThat(initialState.canChangeName).isFalse()
            assertThat(initialState.canChangeAvatar).isFalse()
            assertThat(initialState.canChangeTopic).isFalse()
            // When the asynchronous check completes, the single field we can edit is true
            val settledState = awaitItem()
            assertThat(settledState.canChangeName).isFalse()
            assertThat(settledState.canChangeAvatar).isTrue()
            assertThat(settledState.canChangeTopic).isFalse()
        }
    }

    // Only the event types used by the test are expected, any other type is an error
    @Test
    @Suppress("ElseCaseInsteadOfExhaustiveWhen")
    fun `present - sets canChangeTopic if user has permission`() = runTest {
        val room = aJoinedRoom(
            avatarUrl = AN_AVATAR_URL,
            canSendState = { stateEventType ->
                when (stateEventType) {
                    StateEventType.RoomName -> false
                    StateEventType.RoomAvatar -> false
                    StateEventType.RoomTopic -> true
                    else -> lambdaError()
                }
            }
        )
        val deleteCallback = lambdaRecorder<Uri?, Unit> {}
        val presenter = createRoomDetailsEditPresenter(
            room = room,
            temporaryUriDeleter = FakeTemporaryUriDeleter(deleteCallback),
        )
        presenter.test {
            // Initially false
            val initialState = awaitItem()
            assertThat(initialState.canChangeName).isFalse()
            assertThat(initialState.canChangeAvatar).isFalse()
            assertThat(initialState.canChangeTopic).isFalse()
            // When the asynchronous check completes, the single field we can edit is true
            val settledState = awaitItem()
            assertThat(settledState.canChangeName).isFalse()
            assertThat(settledState.canChangeAvatar).isFalse()
            assertThat(settledState.canChangeTopic).isTrue()
        }
    }

    @Test
    fun `present - updates state in response to changes`() = runTest {
        val room = aJoinedRoom(
            topic = "My topic",
            displayName = "Name",
            avatarUrl = AN_AVATAR_URL,
        )
        val deleteCallback = lambdaRecorder<Uri?, Unit> {}
        val presenter = createRoomDetailsEditPresenter(
            room = room,
            temporaryUriDeleter = FakeTemporaryUriDeleter(deleteCallback),
        )
        presenter.test {
            val initialState = awaitFirstItem()
            assertThat(initialState.roomTopic.text.toString()).isEqualTo("My topic")
            assertThat(initialState.roomRawName.text.toString()).isEqualTo("Name")
            assertThat(initialState.roomAvatarUrl).isEqualTo(AN_AVATAR_URL)
            initialState.roomRawName.setTextAndPlaceCursorAtEnd("Name II")
            // The save button gets enabled
            awaitItem().apply {
                assertThat(saveButtonEnabled).isTrue()
                assertThat(roomTopic.text.toString()).isEqualTo("My topic")
                assertThat(roomRawName.text.toString()).isEqualTo("Name II")
                assertThat(roomAvatarUrl).isEqualTo(AN_AVATAR_URL)
            }
            // Further text changes do not change the state, the TextFieldStates are updated
            initialState.roomRawName.setTextAndPlaceCursorAtEnd("Name III")
            initialState.roomTopic.setTextAndPlaceCursorAtEnd("Another topic")
            assertThat(initialState.roomTopic.text.toString()).isEqualTo("Another topic")
            assertThat(initialState.roomRawName.text.toString()).isEqualTo("Name III")
            initialState.eventSink(RoomDetailsEditEvent.HandleAvatarAction(AvatarAction.Remove))
            awaitItem().apply {
                assertThat(roomTopic.text.toString()).isEqualTo("Another topic")
                assertThat(roomRawName.text.toString()).isEqualTo("Name III")
                assertThat(roomAvatarUrl).isNull()
            }
        }
    }

    @Test
    fun `present - obtains avatar uris from gallery`() = runTest {
        val room = aJoinedRoom(
            topic = "My topic",
            displayName = "Name",
            avatarUrl = AN_AVATAR_URL,
        )
        fakePickerProvider.givenResult(anotherAvatarUri)
        val deleteCallback = lambdaRecorder<Uri?, Unit> {}
        val presenter = createRoomDetailsEditPresenter(
            room = room,
            temporaryUriDeleter = FakeTemporaryUriDeleter(deleteCallback),
        )
        presenter.test {
            val initialState = awaitFirstItem()
            assertThat(initialState.roomAvatarUrl).isEqualTo(AN_AVATAR_URL)
            initialState.eventSink(RoomDetailsEditEvent.HandleAvatarAction(AvatarAction.ChoosePhoto))
            assertThat(awaitItem().roomAvatarUrl).isEqualTo(anotherAvatarUri.toString())
        }
    }

    @Test
    fun `present - obtains avatar uris from camera`() = runTest {
        val room = aJoinedRoom(
            topic = "My topic",
            displayName = "Name",
            avatarUrl = AN_AVATAR_URL,
        )
        fakePickerProvider.givenResult(anotherAvatarUri)
        val fakePermissionsPresenter = FakePermissionsPresenter()
        val deleteCallback = lambdaRecorder<Uri?, Unit> {}
        val presenter = createRoomDetailsEditPresenter(
            room = room,
            permissionsPresenter = fakePermissionsPresenter,
            temporaryUriDeleter = FakeTemporaryUriDeleter(deleteCallback),
        )
        presenter.test {
            val initialState = awaitFirstItem()
            assertThat(initialState.roomAvatarUrl).isEqualTo(AN_AVATAR_URL)
            assertThat(initialState.cameraPermissionState.permissionGranted).isFalse()
            initialState.eventSink(RoomDetailsEditEvent.HandleAvatarAction(AvatarAction.TakePhoto))
            val stateWithAskingPermission = awaitItem()
            assertThat(stateWithAskingPermission.cameraPermissionState.showDialog).isTrue()
            fakePermissionsPresenter.setPermissionGranted()
            val stateWithPermission = awaitItem()
            assertThat(stateWithPermission.cameraPermissionState.permissionGranted).isTrue()
            val stateWithNewAvatar = awaitItem()
            assertThat(stateWithNewAvatar.roomAvatarUrl).isEqualTo(anotherAvatarUri.toString())
            // Do it again, no permission is requested
            fakePickerProvider.givenResult(roomAvatarUri)
            stateWithNewAvatar.eventSink(RoomDetailsEditEvent.HandleAvatarAction(AvatarAction.TakePhoto))
            val stateWithNewAvatar2 = awaitItem()
            assertThat(stateWithNewAvatar2.roomAvatarUrl).isEqualTo(AN_AVATAR_URL)
            deleteCallback.assertions().isCalledExactly(3).withSequence(
                listOf(value(null)),
                listOf(value(roomAvatarUri)),
                listOf(value(anotherAvatarUri)),
            )
        }
    }

    @Test
    fun `present - updates save button state`() = runTest {
        val room = aJoinedRoom(
            topic = "My topic",
            displayName = "Name",
            avatarUrl = AN_AVATAR_URL,
        )
        fakePickerProvider.givenResult(roomAvatarUri)
        val deleteCallback = lambdaRecorder<Uri?, Unit> {}
        val presenter = createRoomDetailsEditPresenter(
            room = room,
            temporaryUriDeleter = FakeTemporaryUriDeleter(deleteCallback),
        )
        presenter.test {
            val initialState = awaitFirstItem()
            assertThat(initialState.saveButtonEnabled).isFalse()
            // Once a change is made, the save button is enabled
            initialState.roomRawName.setTextAndPlaceCursorAtEnd("Name II")
            assertThat(awaitItem().saveButtonEnabled).isTrue()
            // If it's reverted then the save disables again
            initialState.roomRawName.setTextAndPlaceCursorAtEnd("Name")
            assertThat(awaitItem().saveButtonEnabled).isFalse()
            // Make a change...
            initialState.roomTopic.setTextAndPlaceCursorAtEnd("Another topic")
            assertThat(awaitItem().saveButtonEnabled).isTrue()
            // Revert it...
            initialState.roomTopic.setTextAndPlaceCursorAtEnd("My topic")
            assertThat(awaitItem().saveButtonEnabled).isFalse()
            // Make a change...
            initialState.eventSink(RoomDetailsEditEvent.HandleAvatarAction(AvatarAction.Remove))
            assertThat(awaitItem().saveButtonEnabled).isTrue()
            // Revert it...
            initialState.eventSink(RoomDetailsEditEvent.HandleAvatarAction(AvatarAction.ChoosePhoto))
            assertThat(awaitItem().saveButtonEnabled).isFalse()
        }
    }

    @Test
    fun `present - updates save button state when initial values are null`() = runTest {
        val room = aJoinedRoom(
            topic = null,
            displayName = "fallback",
            avatarUrl = null,
        )
        fakePickerProvider.givenResult(roomAvatarUri)
        val deleteCallback = lambdaRecorder<Uri?, Unit> {}
        val presenter = createRoomDetailsEditPresenter(
            room = room,
            temporaryUriDeleter = FakeTemporaryUriDeleter(deleteCallback),
        )
        presenter.test {
            val initialState = awaitFirstItem()
            assertThat(initialState.saveButtonEnabled).isFalse()
            // Once a change is made, the save button is enabled
            initialState.roomRawName.setTextAndPlaceCursorAtEnd("Name II")
            assertThat(awaitItem().saveButtonEnabled).isTrue()
            // If it's reverted then the save disables again
            initialState.roomRawName.setTextAndPlaceCursorAtEnd("fallback")
            assertThat(awaitItem().saveButtonEnabled).isFalse()
            // Make a change...
            initialState.roomTopic.setTextAndPlaceCursorAtEnd("Another topic")
            assertThat(awaitItem().saveButtonEnabled).isTrue()
            // Revert it...
            initialState.roomTopic.setTextAndPlaceCursorAtEnd("")
            assertThat(awaitItem().saveButtonEnabled).isFalse()
            // Make a change...
            initialState.eventSink(RoomDetailsEditEvent.HandleAvatarAction(AvatarAction.ChoosePhoto))
            assertThat(awaitItem().saveButtonEnabled).isTrue()
            // Revert it...
            initialState.eventSink(RoomDetailsEditEvent.HandleAvatarAction(AvatarAction.Remove))
            assertThat(awaitItem().saveButtonEnabled).isFalse()
        }
    }

    @Test
    fun `present - save changes room details if different`() = runTest {
        val setNameResult = lambdaRecorder { _: String -> Result.success(Unit) }
        val setTopicResult = lambdaRecorder { _: String -> Result.success(Unit) }
        val removeAvatarResult = lambdaRecorder<Result<Unit>> { Result.success(Unit) }
        val room = aJoinedRoom(
            topic = "My topic",
            displayName = "Name",
            avatarUrl = AN_AVATAR_URL,
            setNameResult = setNameResult,
            setTopicResult = setTopicResult,
            removeAvatarResult = removeAvatarResult,
        )
        val deleteCallback = lambdaRecorder<Uri?, Unit> {}
        val presenter = createRoomDetailsEditPresenter(
            room = room,
            temporaryUriDeleter = FakeTemporaryUriDeleter(deleteCallback),
        )
        presenter.test {
            val initialState = awaitFirstItem()
            initialState.roomRawName.setTextAndPlaceCursorAtEnd("New name")
            initialState.roomTopic.setTextAndPlaceCursorAtEnd("New topic")
            initialState.eventSink(RoomDetailsEditEvent.HandleAvatarAction(AvatarAction.Remove))
            initialState.eventSink(RoomDetailsEditEvent.Save)
            skipItems(4)
            setNameResult.assertions().isCalledOnce().with(value("New name"))
            setTopicResult.assertions().isCalledOnce().with(value("New topic"))
            removeAvatarResult.assertions().isCalledOnce()
        }
    }

    @Test
    fun `present - save doesn't change room details if they're the same trimmed`() = runTest {
        val room = aJoinedRoom(
            topic = "My topic",
            displayName = "Name",
            avatarUrl = AN_AVATAR_URL,
        )
        val deleteCallback = lambdaRecorder<Uri?, Unit> {}
        val presenter = createRoomDetailsEditPresenter(
            room = room,
            temporaryUriDeleter = FakeTemporaryUriDeleter(deleteCallback),
        )
        presenter.test {
            val initialState = awaitItem()
            initialState.roomRawName.setTextAndPlaceCursorAtEnd("   Name   ")
            initialState.roomTopic.setTextAndPlaceCursorAtEnd("  My topic  ")
            initialState.eventSink(RoomDetailsEditEvent.Save)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `present - save doesn't change topic if it was unset and is now blank`() = runTest {
        val room = aJoinedRoom(
            topic = null,
            displayName = "Name",
            avatarUrl = AN_AVATAR_URL,
        )
        val deleteCallback = lambdaRecorder<Uri?, Unit> {}
        val presenter = createRoomDetailsEditPresenter(
            room = room,
            temporaryUriDeleter = FakeTemporaryUriDeleter(deleteCallback),
        )
        presenter.test {
            val initialState = awaitItem()
            initialState.roomTopic.setTextAndPlaceCursorAtEnd("")
            initialState.eventSink(RoomDetailsEditEvent.Save)
            cancelAndIgnoreRemainingEvents()
            deleteCallback.assertions().isCalledOnce().with(value(null))
        }
    }

    @Test
    fun `present - save doesn't change name if it's now empty`() = runTest {
        val room = aJoinedRoom(
            topic = "My topic",
            displayName = "Name",
            avatarUrl = AN_AVATAR_URL,
        )
        val deleteCallback = lambdaRecorder<Uri?, Unit> {}
        val presenter = createRoomDetailsEditPresenter(
            room = room,
            temporaryUriDeleter = FakeTemporaryUriDeleter(deleteCallback),
        )
        presenter.test {
            val initialState = awaitItem()
            initialState.roomRawName.setTextAndPlaceCursorAtEnd("")
            initialState.eventSink(RoomDetailsEditEvent.Save)
            cancelAndIgnoreRemainingEvents()
            deleteCallback.assertions().isCalledOnce().with(value(null))
        }
    }

    @Test
    fun `present - save processes and sets avatar when processor returns successfully`() = runTest {
        val updateAvatarResult = lambdaRecorder { _: String, _: ByteArray -> Result.success(Unit) }
        val room = aJoinedRoom(
            topic = "My topic",
            displayName = "Name",
            avatarUrl = AN_AVATAR_URL,
            updateAvatarResult = updateAvatarResult,
        )
        val tmpFile = givenPickerReturnsFile()
        val deleteCallback = lambdaRecorder<Uri?, Unit> {}
        val presenter = createRoomDetailsEditPresenter(
            room = room,
            temporaryUriDeleter = FakeTemporaryUriDeleter(deleteCallback),
        )
        try {
            presenter.test {
                val initialState = awaitItem()
                initialState.eventSink(RoomDetailsEditEvent.HandleAvatarAction(AvatarAction.ChoosePhoto))
                initialState.eventSink(RoomDetailsEditEvent.Save)
                skipItems(4)
                updateAvatarResult.assertions().isCalledOnce().with(
                    value(MimeTypes.Jpeg),
                    matching<ByteArray> { it.contentEquals(fakeFileContents) }
                )
                // The last one is the picked file, released once it has been uploaded.
                deleteCallback.assertions().isCalledExactly(3).withSequence(
                    listOf(value(null)),
                    listOf(value(roomAvatarUri)),
                    listOf(value(anotherAvatarUri)),
                )
            }
        } finally {
            tmpFile.delete()
        }
    }

    @Test
    fun `present - save does not set avatar data if processor fails`() = runTest {
        val room = aJoinedRoom(
            topic = "My topic",
            displayName = "Name",
            avatarUrl = AN_AVATAR_URL,
        )
        fakePickerProvider.givenResult(anotherAvatarUri)
        fakeMediaPreProcessor.givenResult(Result.failure(RuntimeException("Oh no")))
        val deleteCallback = lambdaRecorder<Uri?, Unit> {}
        val presenter = createRoomDetailsEditPresenter(
            room = room,
            temporaryUriDeleter = FakeTemporaryUriDeleter(deleteCallback),
        )
        presenter.test {
            val initialState = awaitItem()
            initialState.eventSink(RoomDetailsEditEvent.HandleAvatarAction(AvatarAction.ChoosePhoto))
            initialState.eventSink(RoomDetailsEditEvent.Save)
            skipItems(3)
            assertThat(awaitItem().saveAction).isInstanceOf(AsyncAction.Failure::class.java)
        }
    }

    @Test
    fun `present - sets save action to failure if name update fails`() = runTest {
        val room = aJoinedRoom(
            topic = "My topic",
            displayName = "Name",
            avatarUrl = AN_AVATAR_URL,
            setNameResult = { Result.failure(RuntimeException("!")) },
        )
        saveAndAssertFailure(room, deleteCallbackNumberOfInvocation = 1) { it.roomRawName.setTextAndPlaceCursorAtEnd("New name") }
    }

    @Test
    fun `present - sets save action to failure if topic update fails`() = runTest {
        val room = aJoinedRoom(
            topic = "My topic",
            displayName = "Name",
            avatarUrl = AN_AVATAR_URL,
            setTopicResult = { Result.failure(RuntimeException("!")) },
        )
        saveAndAssertFailure(room, deleteCallbackNumberOfInvocation = 1) { it.roomTopic.setTextAndPlaceCursorAtEnd("New topic") }
    }

    @Test
    fun `present - sets save action to failure if removing avatar fails`() = runTest {
        val room = aJoinedRoom(
            topic = "My topic",
            displayName = "Name",
            avatarUrl = AN_AVATAR_URL,
            removeAvatarResult = { Result.failure(RuntimeException("!")) },
        )
        saveAndAssertFailure(room, deleteCallbackNumberOfInvocation = 2) { it.eventSink(RoomDetailsEditEvent.HandleAvatarAction(AvatarAction.Remove)) }
    }

    @Test
    fun `present - sets save action to failure if setting avatar fails`() = runTest {
        val tmpFile = givenPickerReturnsFile()
        val room = aJoinedRoom(
            topic = "My topic",
            displayName = "Name",
            avatarUrl = AN_AVATAR_URL,
            updateAvatarResult = { _, _ -> Result.failure(RuntimeException("!")) },
        )
        try {
            saveAndAssertFailure(room, deleteCallbackNumberOfInvocation = 2) {
                it.eventSink(RoomDetailsEditEvent.HandleAvatarAction(AvatarAction.ChoosePhoto))
            }
        } finally {
            tmpFile.delete()
        }
    }

    @Test
    fun `present - CancelSaveChanges resets save action state`() = runTest {
        val tmpFile = givenPickerReturnsFile()
        val room = aJoinedRoom(
            topic = "My topic",
            displayName = "Name",
            avatarUrl = AN_AVATAR_URL,
            setTopicResult = { Result.failure(RuntimeException("!")) },
        )
        val deleteCallback = lambdaRecorder<Uri?, Unit> {}
        val presenter = createRoomDetailsEditPresenter(
            room = room,
            temporaryUriDeleter = FakeTemporaryUriDeleter(deleteCallback),
        )
        try {
            presenter.test {
                val initialState = awaitItem()
                initialState.roomTopic.setTextAndPlaceCursorAtEnd("foo")
                initialState.eventSink(RoomDetailsEditEvent.Save)
                skipItems(3)
                assertThat(awaitItem().saveAction).isInstanceOf(AsyncAction.Failure::class.java)
                initialState.eventSink(RoomDetailsEditEvent.CloseDialog)
                assertThat(awaitItem().saveAction).isInstanceOf(AsyncAction.Uninitialized::class.java)
            }
        } finally {
            tmpFile.delete()
        }
    }

    @Test
    fun `present - leave without saving - cancel`() = runTest {
        val room = aJoinedRoom(
            displayName = "Name",
        )
        val deleteCallback = lambdaRecorder<Uri?, Unit> {}
        val presenter = createRoomDetailsEditPresenter(
            room = room,
            temporaryUriDeleter = FakeTemporaryUriDeleter(deleteCallback),
        )
        presenter.test {
            val initialState = awaitFirstItem()
            assertThat(initialState.saveButtonEnabled).isFalse()
            // Once a change is made, the save button is enabled
            initialState.roomRawName.setTextAndPlaceCursorAtEnd("Name edited")
            awaitItem().apply {
                assertThat(saveButtonEnabled).isTrue()
                eventSink(RoomDetailsEditEvent.OnBackPress)
            }
            awaitItem().apply {
                assertThat(saveAction).isEqualTo(AsyncAction.ConfirmingCancellation)
                eventSink(RoomDetailsEditEvent.CloseDialog)
            }
            assertThat(awaitItem().saveAction).isEqualTo(AsyncAction.Uninitialized)
        }
    }

    @Test
    fun `present - leave no changes, no confirmation`() = runTest {
        val room = aJoinedRoom(
            displayName = "Name",
        )
        val presenter = createRoomDetailsEditPresenter(
            room = room,
            temporaryUriDeleter = FakeTemporaryUriDeleter {},
        )
        presenter.test {
            val initialState = awaitFirstItem()
            assertThat(initialState.saveButtonEnabled).isFalse()
            initialState.eventSink(RoomDetailsEditEvent.OnBackPress)
            assertThat(awaitItem().saveAction).isEqualTo(AsyncAction.Success(Unit))
        }
    }

    @Test
    fun `present - leave without saving - confirm`() = runTest {
        val room = aJoinedRoom(
            displayName = "Name",
            canSendState = { _ -> true }
        )
        val presenter = createRoomDetailsEditPresenter(
            room = room,
            temporaryUriDeleter = FakeTemporaryUriDeleter {},
        )
        presenter.test {
            val initialState = awaitFirstItem()
            assertThat(initialState.saveButtonEnabled).isFalse()
            // Once a change is made, the save button is enabled
            initialState.roomRawName.setTextAndPlaceCursorAtEnd("Name edited")
            awaitItem().apply {
                assertThat(saveButtonEnabled).isTrue()
                eventSink(RoomDetailsEditEvent.OnBackPress)
            }
            awaitItem().apply {
                assertThat(saveAction).isEqualTo(AsyncAction.ConfirmingCancellation)
                eventSink(RoomDetailsEditEvent.OnBackPress)
            }
            assertThat(awaitItem().saveAction).isEqualTo(AsyncAction.Success(Unit))
        }
    }

    private suspend fun saveAndAssertFailure(
        room: JoinedRoom,
        deleteCallbackNumberOfInvocation: Int = 2,
        action: (RoomDetailsEditState) -> Unit,
    ) {
        val deleteCallback = lambdaRecorder<Uri?, Unit> {}
        val presenter = createRoomDetailsEditPresenter(
            room = room,
            temporaryUriDeleter = FakeTemporaryUriDeleter(deleteCallback),
        )
        presenter.test {
            val initialState = awaitFirstItem()
            action(initialState)
            initialState.eventSink(RoomDetailsEditEvent.Save)
            skipItems(1)
            assertThat(awaitItem().saveAction).isInstanceOf(AsyncAction.Loading::class.java)
            assertThat(awaitItem().saveAction).isInstanceOf(AsyncAction.Failure::class.java)
            deleteCallback.assertions().isCalledExactly(deleteCallbackNumberOfInvocation)
        }
    }

    private fun givenPickerReturnsFile(): File {
        val tmpFile = File.createTempFile("test", "jpg")
        tmpFile.writeBytes(fakeFileContents)
        fakePickerProvider.givenResult(anotherAvatarUri)
        fakeMediaPreProcessor.givenResult(
            Result.success(
                MediaUploadInfo.AnyFile(
                    file = tmpFile,
                    fileInfo = mockk(),
                )
            )
        )
        return tmpFile
    }

    private fun aJoinedRoom(
        avatarUrl: String? = AN_AVATAR_URL,
        displayName: String = A_ROOM_NAME,
        rawName: String = displayName,
        topic: String? = A_ROOM_TOPIC,
        setNameResult: (String) -> Result<Unit> = { Result.success(Unit) },
        setTopicResult: (String) -> Result<Unit> = { Result.success(Unit) },
        updateAvatarResult: (String, ByteArray) -> Result<Unit> = { _, _ -> Result.success(Unit) },
        removeAvatarResult: () -> Result<Unit> = { Result.success(Unit) },
        canSendState: (StateEventType) -> Boolean = { true },
    ): JoinedRoom {
        return FakeJoinedRoom(
            baseRoom = FakeBaseRoom(
                roomPermissions = FakeRoomPermissions(
                    canSendState = canSendState,
                ),
                initialRoomInfo = aRoomInfo(
                    name = displayName,
                    topic = topic,
                    avatarUrl = avatarUrl,
                    rawName = rawName
                )
            ),
            setNameResult = setNameResult,
            setTopicResult = setTopicResult,
            updateAvatarResult = updateAvatarResult,
            removeAvatarResult = removeAvatarResult,
        )
    }

    companion object {
        private const val ANOTHER_AVATAR_URL = "example://camera/foo.jpg"
    }
}

private suspend fun <T> ReceiveTurbine<T>.awaitFirstItem(): T {
    skipItems(1)
    return awaitItem()
}
