/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

@file:OptIn(ExperimentalCoroutinesApi::class)

package io.element.android.features.messages.impl.attachments

import android.net.Uri
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.IntSize
import androidx.core.net.toUri
import com.google.common.truth.Truth.assertThat
import io.element.android.features.messages.impl.attachments.preview.AttachmentsPreviewEvent
import io.element.android.features.messages.impl.attachments.preview.AttachmentsPreviewPresenter
import io.element.android.features.messages.impl.attachments.preview.OnDoneListener
import io.element.android.features.messages.impl.attachments.preview.SendActionState
import io.element.android.features.messages.impl.attachments.preview.imageeditor.AttachmentImageEditor
import io.element.android.features.messages.impl.attachments.preview.imageeditor.AttachmentImageEdits
import io.element.android.features.messages.impl.attachments.preview.imageeditor.EditedLocalMedia
import io.element.android.features.messages.impl.attachments.preview.imageeditor.NormalizedCropRect
import io.element.android.features.messages.impl.attachments.preview.imageeditor.assertIsSimilarTo
import io.element.android.features.messages.impl.attachments.video.MediaOptimizationSelectorState
import io.element.android.features.messages.impl.attachments.video.VideoCompressionPresetSelector
import io.element.android.features.messages.impl.attachments.video.VideoUploadEstimation
import io.element.android.features.messages.impl.fixtures.aMediaAttachment
import io.element.android.features.messages.test.attachments.video.FakeMediaOptimizationSelectorPresenterFactory
import io.element.android.libraries.androidutils.file.OutgoingFiles
import io.element.android.libraries.androidutils.file.TempDirectory
import io.element.android.libraries.androidutils.file.TemporaryUriDeleter
import io.element.android.libraries.architecture.AsyncData
import io.element.android.libraries.core.mimetype.MimeTypes
import io.element.android.libraries.markup.MarkupStroke
import io.element.android.libraries.markup.MarkupTool
import io.element.android.libraries.matrix.api.core.EventId
import io.element.android.libraries.matrix.api.media.AudioInfo
import io.element.android.libraries.matrix.api.media.FileInfo
import io.element.android.libraries.matrix.api.media.GalleryItemInfo
import io.element.android.libraries.matrix.api.media.ImageInfo
import io.element.android.libraries.matrix.api.media.MediaUploadHandler
import io.element.android.libraries.matrix.api.media.VideoInfo
import io.element.android.libraries.matrix.api.permalink.MentionLinkBuilder
import io.element.android.libraries.matrix.api.room.JoinedRoom
import io.element.android.libraries.matrix.api.timeline.Timeline
import io.element.android.libraries.matrix.test.A_CAPTION
import io.element.android.libraries.matrix.test.media.FakeMediaUploadHandler
import io.element.android.libraries.matrix.test.permalink.FakeMentionLinkBuilder
import io.element.android.libraries.matrix.test.room.FakeJoinedRoom
import io.element.android.libraries.matrix.test.timeline.FakeTimeline
import io.element.android.libraries.mediaupload.api.MediaOptimizationConfig
import io.element.android.libraries.mediaupload.api.MediaPreProcessor
import io.element.android.libraries.mediaupload.api.MediaSenderFactory
import io.element.android.libraries.mediaupload.api.MediaUploadInfo
import io.element.android.libraries.mediaupload.impl.DefaultMediaSender
import io.element.android.libraries.mediaupload.test.FakeMediaOptimizationConfigProvider
import io.element.android.libraries.mediaupload.test.FakeMediaPreProcessor
import io.element.android.libraries.mediaviewer.api.aVideoMediaInfo
import io.element.android.libraries.mediaviewer.api.anApkMediaInfo
import io.element.android.libraries.mediaviewer.api.anImageMediaInfo
import io.element.android.libraries.mediaviewer.api.local.LocalMedia
import io.element.android.libraries.mediaviewer.test.viewer.aLocalMedia
import io.element.android.libraries.preferences.api.store.VideoCompressionPreset
import io.element.android.tests.testutils.WarmUpRule
import io.element.android.tests.testutils.awaitLastSequentialItem
import io.element.android.tests.testutils.consumeItemsUntilPredicate
import io.element.android.tests.testutils.fake.FakeTemporaryUriDeleter
import io.element.android.tests.testutils.lambda.any
import io.element.android.tests.testutils.lambda.lambdaError
import io.element.android.tests.testutils.lambda.lambdaRecorder
import io.element.android.tests.testutils.lambda.value
import io.element.android.tests.testutils.robolectric.RobolectricTest
import io.element.android.tests.testutils.test
import io.element.android.tests.testutils.testCoroutineDispatchers
import io.mockk.every
import io.mockk.mockk
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.io.path.createTempFile

/** Mocked: a real ImageBitmap needs a graphics stack these tests don't have, and nothing here draws it. */
private val A_MARKUP_IMAGE: ImageBitmap = mockk(relaxed = true)

class AttachmentsPreviewPresenterTest : RobolectricTest() {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @get:Rule
    val warmUpRule = WarmUpRule()

    private val mockMediaUrl: Uri = mockk("localMediaUri") {
        every { path } returns "/path/to/media"
    }

    @Test
    fun `present - initial state`() = runTest {
        createAttachmentsPreviewPresenter().test {
            skipItems(1)
            val initialState = awaitItem()
            assertThat(initialState.sendActionState).isEqualTo(SendActionState.Idle)
        }
    }

    @Test
    fun `present - send media success scenario`() = runTest {
        val sendFileResult =
            lambdaRecorder<File, FileInfo, String?, String?, EventId?, Result<FakeMediaUploadHandler>> { _, _, _, _, _ ->
                Result.success(FakeMediaUploadHandler())
            }
        val room = FakeJoinedRoom(
            liveTimeline = FakeTimeline().apply {
                sendFileLambda = sendFileResult
            },
        )
        val onDoneListener = lambdaRecorder<Unit> { }
        val mediaPreProcessor = FakeMediaPreProcessor()
        val presenter = createAttachmentsPreviewPresenter(
            room = room,
            mediaPreProcessor = mediaPreProcessor,
            onDoneListener = { onDoneListener() },
        )
        presenter.test {
            skipItems(1)
            val initialState = awaitItem()
            assertThat(initialState.sendActionState).isEqualTo(SendActionState.Idle)
            assertThat(awaitItem().sendActionState).isEqualTo(SendActionState.Sending.Processing(displayProgress = false))
            initialState.eventSink(AttachmentsPreviewEvent.SendAttachment)
            assertThat(awaitItem().sendActionState).isEqualTo(SendActionState.Sending.Processing(displayProgress = true))
            assertThat(awaitItem().sendActionState).isEqualTo(SendActionState.Sending.ReadyToUpload(listOf(mediaUploadInfo)))
            assertThat(awaitItem().sendActionState).isEqualTo(SendActionState.Sending.Uploading(listOf(mediaUploadInfo)))
            assertThat(awaitItem().sendActionState).isEqualTo(SendActionState.Done)
            sendFileResult.assertions().isCalledOnce()
            onDoneListener.assertions().isCalledOnce()
        }
    }

    @Test
    fun `present - send media after pre-processing success scenario`() = runTest {
        val sendFileResult =
            lambdaRecorder<File, FileInfo, String?, String?, EventId?, Result<FakeMediaUploadHandler>> { _, _, _, _, _ ->
                Result.success(FakeMediaUploadHandler())
            }
        val room = FakeJoinedRoom(
            liveTimeline = FakeTimeline().apply {
                sendFileLambda = sendFileResult
            },
        )
        val onDoneListener = lambdaRecorder<Unit> { }
        val processLatch = CompletableDeferred<Unit>()
        val mediaPreProcessor = FakeMediaPreProcessor(processLatch)
        val presenter = createAttachmentsPreviewPresenter(
            room = room,
            mediaPreProcessor = mediaPreProcessor,
            onDoneListener = { onDoneListener() },
        )
        presenter.test {
            skipItems(1)
            val initialState = awaitItem()
            assertThat(initialState.sendActionState).isEqualTo(SendActionState.Idle)
            // Pre-processing finishes
            processLatch.complete(Unit)
            advanceUntilIdle()
            assertThat(awaitItem().sendActionState).isEqualTo(SendActionState.Sending.Processing(displayProgress = false))
            initialState.eventSink(AttachmentsPreviewEvent.SendAttachment)
            assertThat(awaitItem().sendActionState).isEqualTo(SendActionState.Sending.ReadyToUpload(listOf(mediaUploadInfo)))
            assertThat(awaitItem().sendActionState).isEqualTo(SendActionState.Sending.Uploading(listOf(mediaUploadInfo)))
            assertThat(awaitItem().sendActionState).isEqualTo(SendActionState.Done)
            sendFileResult.assertions().isCalledOnce()
            onDoneListener.assertions().isCalledOnce()
        }
    }

    @Test
    fun `present - send media before pre-processing success scenario`() = runTest {
        val sendFileResult =
            lambdaRecorder<File, FileInfo, String?, String?, EventId?, Result<FakeMediaUploadHandler>> { _, _, _, _, _ ->
                Result.success(FakeMediaUploadHandler())
            }
        val room = FakeJoinedRoom(
            liveTimeline = FakeTimeline().apply {
                sendFileLambda = sendFileResult
            },
        )
        val onDoneListener = lambdaRecorder<Unit> { }
        val processLatch = CompletableDeferred<Unit>()
        val mediaPreProcessor = FakeMediaPreProcessor(processLatch)
        val presenter = createAttachmentsPreviewPresenter(
            room = room,
            mediaPreProcessor = mediaPreProcessor,
            onDoneListener = { onDoneListener() },
        )
        presenter.test {
            skipItems(1)
            val initialState = awaitItem()
            assertThat(initialState.sendActionState).isEqualTo(SendActionState.Idle)
            assertThat(awaitItem().sendActionState).isEqualTo(SendActionState.Sending.Processing(displayProgress = false))
            initialState.eventSink(AttachmentsPreviewEvent.SendAttachment)
            // Pre-processing finishes
            processLatch.complete(Unit)
            assertThat(awaitItem().sendActionState).isEqualTo(SendActionState.Sending.Processing(displayProgress = true))
            assertThat(awaitItem().sendActionState).isEqualTo(SendActionState.Sending.ReadyToUpload(listOf(mediaUploadInfo)))
            assertThat(awaitItem().sendActionState).isEqualTo(SendActionState.Sending.Uploading(listOf(mediaUploadInfo)))
            assertThat(awaitItem().sendActionState).isEqualTo(SendActionState.Done)
            sendFileResult.assertions().isCalledOnce()
            onDoneListener.assertions().isCalledOnce()
        }
    }

    @Test
    fun `present - send media with pre-processing failure after user sends media`() = runTest {
        val room = FakeJoinedRoom()
        val onDoneListener = lambdaRecorder<Unit> { }
        val processLatch = CompletableDeferred<Unit>()
        val presenter = createAttachmentsPreviewPresenter(
            room = room,
            mediaPreProcessor = FakeMediaPreProcessor().apply {
                givenResult(Result.failure(Exception()))
            },
            onDoneListener = { onDoneListener() },
        )
        presenter.test {
            skipItems(1)
            val initialState = awaitItem()
            assertThat(initialState.sendActionState).isEqualTo(SendActionState.Idle)
            initialState.eventSink(AttachmentsPreviewEvent.SendAttachment)
            assertThat(awaitItem().sendActionState).isEqualTo(SendActionState.Sending.Processing(displayProgress = false))
            // Pre-processing finishes
            processLatch.complete(Unit)
            assertThat(awaitItem().sendActionState).isInstanceOf(SendActionState.Failure::class.java)
        }
    }

    @Test
    fun `present - send media with pre-processing failure before user sends media`() = runTest {
        val room = FakeJoinedRoom()
        val onDoneListener = lambdaRecorder<Unit> { }
        val processLatch = CompletableDeferred<Unit>()
        val presenter = createAttachmentsPreviewPresenter(
            room = room,
            mediaPreProcessor = FakeMediaPreProcessor().apply {
                givenResult(Result.failure(Exception()))
            },
            onDoneListener = { onDoneListener() },
        )
        presenter.test {
            skipItems(1)
            val initialState = awaitItem()
            assertThat(initialState.sendActionState).isEqualTo(SendActionState.Idle)
            // Pre-processing finishes
            processLatch.complete(Unit)
            advanceUntilIdle()
            initialState.eventSink(AttachmentsPreviewEvent.SendAttachment)
            assertThat(awaitItem().sendActionState).isEqualTo(SendActionState.Sending.Processing(displayProgress = false))
            assertThat(awaitItem().sendActionState).isInstanceOf(SendActionState.Failure::class.java)
        }
    }

    @Test
    fun `present - pre-processing leaves the source alone, the editors still read it`() = runTest {
        val source = File.createTempFile("source", ".jpg").apply { writeText("original bytes") }
        val deleteCallback = lambdaRecorder<Uri?, Unit> {}
        val presenter = createAttachmentsPreviewPresenter(
            attachments = listOf(aMediaAttachment(aLocalMedia(uri = source.toUri()))),
            mediaPreProcessor = FakeMediaPreProcessor(),
            temporaryUriDeleter = FakeTemporaryUriDeleter(deleteCallback),
        )
        presenter.test {
            skipItems(1)
            awaitItem()
            advanceUntilIdle()

            // This is the bug: pre-processing used to consume the source, and the editors
            // then opened on a file that was no longer there.
            assertThat(source.exists()).isTrue()
            assertThat(source.readText()).isEqualTo("original bytes")
            deleteCallback.assertions().isNeverCalled()
            cancelAndIgnoreRemainingEvents()
        }
        source.delete()
    }

    @Test
    fun `present - the source is released once it has been sent`() = runTest {
        val deleteCallback = lambdaRecorder<Uri?, Unit> {}
        val presenter = createAttachmentsPreviewPresenter(
            room = FakeJoinedRoom(
                liveTimeline = FakeTimeline().apply {
                    sendFileLambda = { _, _, _, _, _ -> Result.success(FakeMediaUploadHandler()) }
                }
            ),
            mediaPreProcessor = FakeMediaPreProcessor(),
            temporaryUriDeleter = FakeTemporaryUriDeleter(deleteCallback),
            onDoneListener = { },
        )
        presenter.test {
            skipItems(1)
            val initialState = awaitItem()
            initialState.eventSink(AttachmentsPreviewEvent.SendAttachment)
            assertThat(awaitItem().sendActionState).isEqualTo(SendActionState.Sending.Processing(displayProgress = false))
            assertThat(awaitItem().sendActionState).isInstanceOf(SendActionState.Sending.ReadyToUpload::class.java)
            assertThat(awaitItem().sendActionState).isInstanceOf(SendActionState.Sending.Uploading::class.java)
            assertThat(awaitItem().sendActionState).isEqualTo(SendActionState.Done)
            advanceUntilIdle()

            // Nothing deletes it during pre-processing, so the preview must once it is sent.
            deleteCallback.assertions().isCalledOnce()
        }
    }

    @Test
    fun `present - resetting the edits goes back to the source, not the deleted export`() = runTest {
        val source = File.createTempFile("source", ".jpg").apply { writeText("original bytes") }
        val editedFile = File.createTempFile("edited", ".jpg").apply { writeText("edited bytes") }
        val presenter = createAttachmentsPreviewPresenter(
            attachments = listOf(aMediaAttachment(aLocalMedia(uri = source.toUri()))),
            attachmentImageEditor = FakeAttachmentImageEditor { _ ->
                Result.success(
                    EditedLocalMedia(
                        localMedia = aLocalMedia(uri = editedFile.toUri()),
                        file = editedFile,
                    )
                )
            },
        )
        presenter.test {
            val initialState = awaitItem()
            initialState.eventSink(AttachmentsPreviewEvent.OpenImageEditor)
            val editorState = consumeItemsUntilPredicate { it.imageEditorState != null }.last()

            // Rotate and validate: the attachment now points at the exported file.
            editorState.eventSink(AttachmentsPreviewEvent.RotateImageToTheLeft)
            val rotated = consumeItemsUntilPredicate { it.imageEditorState?.edits?.hasChanges == true }.last()
            rotated.eventSink(AttachmentsPreviewEvent.ApplyImageEdits)
            val applied = consumeItemsUntilPredicate { !it.isApplyingImageEdits && it.imageEditorState == null }.last()

            // Reopen, reset, validate: the export is deleted, so it must not be pointed at.
            applied.eventSink(AttachmentsPreviewEvent.OpenImageEditor)
            val reopened = consumeItemsUntilPredicate { it.imageEditorState != null }.last()
            reopened.eventSink(AttachmentsPreviewEvent.ResetImageEdits)
            val afterReset = consumeItemsUntilPredicate { it.imageEditorState?.edits?.hasChanges == false }.last()
            afterReset.eventSink(AttachmentsPreviewEvent.ApplyImageEdits)
            val finalState = consumeItemsUntilPredicate { it.imageEditorState == null }.last()

            val shown = (finalState.attachments.first() as Attachment.Media).localMedia.uri
            assertThat(shown).isEqualTo(source.toUri())
            assertThat(editedFile.exists()).isFalse()
            cancelAndIgnoreRemainingEvents()
        }
        source.delete()
    }

    @Test
    fun `present - leaving the screen while the upload runs leaves its files alone`() = runTest {
        val uploadStarted = CompletableDeferred<Unit>()
        val finishUpload = CompletableDeferred<Result<Unit>>()
        var preparedFile: File? = null
        val presenter = createAttachmentsPreviewPresenter(
            room = FakeJoinedRoom(
                liveTimeline = FakeTimeline().apply {
                    sendFileLambda = { _, _, _, _, _ ->
                        Result.success(
                            object : MediaUploadHandler {
                                override suspend fun await(): Result<Unit> {
                                    uploadStarted.complete(Unit)
                                    return finishUpload.await()
                                }

                                override fun cancel() = Unit
                            }
                        )
                    }
                }
            ),
            mediaPreProcessor = aFilePreProcessor { preparedFile = it },
            onDoneListener = { },
        )
        presenter.test {
            skipItems(1)
            awaitItem().eventSink(AttachmentsPreviewEvent.SendAttachment)
            consumeItemsUntilPredicate { it.sendActionState is SendActionState.Sending.Uploading }
            uploadStarted.await()
            assertThat(preparedFile?.exists()).isTrue()
            cancelAndIgnoreRemainingEvents()
        }
        advanceUntilIdle()

        // The screen is gone, the upload is not: cancelling does not stop it reading these files.
        assertThat(preparedFile?.exists()).isTrue()
        finishUpload.complete(Result.success(Unit))
    }

    @Test
    fun `present - leaving the screen releases its temporary files`() = runTest {
        var preparedFile: File? = null
        val presenter = createAttachmentsPreviewPresenter(
            mediaPreProcessor = aFilePreProcessor { preparedFile = it },
            onDoneListener = { },
        )
        presenter.test {
            consumeItemsUntilPredicate { it.sendActionState is SendActionState.Sending.ReadyToUpload }
            assertThat(preparedFile?.exists()).isTrue()
            cancelAndIgnoreRemainingEvents()
        }
        advanceUntilIdle()

        assertThat(preparedFile?.exists()).isFalse()
    }

    @Test
    fun `present - leaving the screen releases an edited image`() = runTest {
        var editedFile: File? = null
        val presenter = createAttachmentsPreviewPresenter(
            displayMediaQualitySelectorViews = true,
            onDoneListener = OnDoneListener {},
            attachmentImageEditor = FakeAttachmentImageEditor { into ->
                val file = into.newFile(extension = "jpeg").apply { writeText("edited") }
                editedFile = file
                Result.success(
                    EditedLocalMedia(
                        localMedia = aLocalMedia(uri = file.toUri()),
                        file = file,
                    )
                )
            },
        )
        presenter.test {
            val initialState = awaitItem()
            initialState.eventSink(AttachmentsPreviewEvent.OpenImageEditor)
            val editorState = consumeItemsUntilPredicate { it.imageEditorState != null }.last()

            // Applying no edits goes back to the source instead of exporting, so crop first.
            editorState.eventSink(
                AttachmentsPreviewEvent.UpdateImageCropRect(NormalizedCropRect(left = 0.1f, top = 0.1f, right = 0.9f, bottom = 0.9f))
            )
            awaitItem().eventSink(AttachmentsPreviewEvent.ApplyImageEdits)
            consumeItemsUntilPredicate { !it.isApplyingImageEdits && it.imageEditorState == null }.last()

            // In the screen's own directory, so leaving releases it with everything else.
            assertThat(editedFile?.exists()).isTrue()
            assertThat(editedFile?.canonicalPath).startsWith(temporaryFolder.root.canonicalPath)
            cancelAndIgnoreRemainingEvents()
        }
        advanceUntilIdle()

        assertThat(editedFile?.exists()).isFalse()
    }

    @Test
    fun `present - each attachment is prepared in a directory of its own`() = runTest {
        val files = mutableListOf<File>()
        val presenter = createAttachmentsPreviewPresenter(
            attachments = listOf(
                aMediaAttachment(aLocalMedia(uri = mockMediaUrl)),
                aMediaAttachment(aLocalMedia(uri = mockMediaUrl)),
            ),
            // Both are written under the same name, so only separate directories keep them apart.
            mediaPreProcessor = aFilePreProcessor { files += it },
            onDoneListener = { },
        )
        presenter.test {
            consumeItemsUntilPredicate { it.sendActionState is SendActionState.Sending.ReadyToUpload }

            assertThat(files).hasSize(2)
            assertThat(files[0].path).isNotEqualTo(files[1].path)
            assertThat(files.map { it.exists() }).containsExactly(true, true)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `present - sending a gallery reports that it is uploading`() = runTest {
        val presenter = createAttachmentsPreviewPresenter(
            attachments = listOf(
                aMediaAttachment(aLocalMedia(uri = mockMediaUrl)),
                aMediaAttachment(aLocalMedia(uri = mockMediaUrl)),
            ),
            room = FakeJoinedRoom(
                liveTimeline = FakeTimeline().apply {
                    sendGalleryLambda = { _, _, _, _ -> Result.success(FakeMediaUploadHandler()) }
                }
            ),
            onDoneListener = { },
        )
        presenter.test {
            skipItems(1)
            awaitItem().eventSink(AttachmentsPreviewEvent.SendAttachment)

            // Without it the screen stays interactive, and Back would delete the files being uploaded.
            val states = consumeItemsUntilPredicate { it.sendActionState == SendActionState.Done }
            assertThat(states.any { it.sendActionState is SendActionState.Sending.Uploading }).isTrue()
        }
    }

    @Test
    fun `present - cancel scenario`() = runTest {
        val onDoneListener = lambdaRecorder<Unit> { }
        val deleteCallback = lambdaRecorder<Uri?, Unit> {}
        val mediaPreProcessor = FakeMediaPreProcessor()
        val presenter = createAttachmentsPreviewPresenter(
            mediaPreProcessor = mediaPreProcessor,
            temporaryUriDeleter = FakeTemporaryUriDeleter(deleteCallback),
            onDoneListener = { onDoneListener() },
        )
        presenter.test {
            skipItems(1)
            val initialState = awaitItem()
            assertThat(initialState.sendActionState).isEqualTo(SendActionState.Idle)
            initialState.eventSink(AttachmentsPreviewEvent.CancelAndDismiss)
            assertThat(awaitItem().sendActionState).isEqualTo(SendActionState.Done)
            deleteCallback.assertions().isCalledOnce()
            onDoneListener.assertions().isCalledOnce()
        }
    }

    @Test
    fun `present - send image with caption success scenario`() = runTest {
        val sendImageResult =
            lambdaRecorder { _: File, _: File?, _: ImageInfo, _: String?, _: String?, _: EventId? ->
                Result.success(FakeMediaUploadHandler())
            }
        val mediaPreProcessor = FakeMediaPreProcessor().apply {
            givenImageResult()
        }
        val room = FakeJoinedRoom(
            liveTimeline = FakeTimeline().apply {
                sendImageLambda = sendImageResult
            },
        )
        val onDoneListener = lambdaRecorder<Unit> { }
        val presenter = createAttachmentsPreviewPresenter(
            room = room,
            mediaPreProcessor = mediaPreProcessor,
            onDoneListener = { onDoneListener() },
        )
        presenter.test {
            skipItems(1)
            val initialState = awaitItem()
            assertThat(initialState.sendActionState).isEqualTo(SendActionState.Idle)
            initialState.textEditorState.setMarkdown(A_CAPTION)
            initialState.eventSink(AttachmentsPreviewEvent.SendAttachment)
            assertThat(awaitItem().sendActionState).isEqualTo(SendActionState.Sending.Processing(displayProgress = false))
            assertThat(awaitItem().sendActionState).isInstanceOf(SendActionState.Sending.ReadyToUpload::class.java)
            assertThat(awaitItem().sendActionState).isInstanceOf(SendActionState.Sending.Uploading::class.java)
            assertThat(awaitItem().sendActionState).isEqualTo(SendActionState.Done)
            sendImageResult.assertions().isCalledOnce().with(
                any(),
                any(),
                any(),
                value(A_CAPTION),
                any(),
                any(),
            )
            onDoneListener.assertions().isCalledOnce()
        }
    }

    @Test
    fun `present - send video with caption success scenario`() = runTest {
        val sendVideoResult =
            lambdaRecorder { _: File, _: File?, _: VideoInfo, _: String?, _: String?, _: EventId? ->
                Result.success(FakeMediaUploadHandler())
            }
        val mediaPreProcessor = FakeMediaPreProcessor().apply {
            givenVideoResult()
        }
        val room = FakeJoinedRoom(
            liveTimeline = FakeTimeline().apply {
                sendVideoLambda = sendVideoResult
            },
        )
        val onDoneListener = lambdaRecorder<Unit> { }
        val presenter = createAttachmentsPreviewPresenter(
            room = room,
            mediaPreProcessor = mediaPreProcessor,
            onDoneListener = { onDoneListener() },
        )
        presenter.test {
            skipItems(1)
            val initialState = awaitItem()
            assertThat(initialState.sendActionState).isEqualTo(SendActionState.Idle)
            initialState.textEditorState.setMarkdown(A_CAPTION)
            initialState.eventSink(AttachmentsPreviewEvent.SendAttachment)
            assertThat(awaitItem().sendActionState).isEqualTo(SendActionState.Sending.Processing(displayProgress = false))
            assertThat(awaitItem().sendActionState).isInstanceOf(SendActionState.Sending.ReadyToUpload::class.java)
            assertThat(awaitItem().sendActionState).isInstanceOf(SendActionState.Sending.Uploading::class.java)
            assertThat(awaitItem().sendActionState).isEqualTo(SendActionState.Done)
            sendVideoResult.assertions().isCalledOnce().with(
                any(),
                any(),
                any(),
                value(A_CAPTION),
                any(),
                any(),
            )
            onDoneListener.assertions().isCalledOnce()
        }
    }

    @Test
    fun `present - send audio with caption success scenario`() = runTest {
        val sendAudioResult =
            lambdaRecorder<File, AudioInfo, String?, String?, EventId?, Result<FakeMediaUploadHandler>> { _, _, _, _, _ ->
                Result.success(FakeMediaUploadHandler())
            }
        val mediaPreProcessor = FakeMediaPreProcessor().apply {
            givenAudioResult()
        }
        val room = FakeJoinedRoom(
            liveTimeline = FakeTimeline().apply {
                sendAudioLambda = sendAudioResult
            },
        )
        val onDoneListener = lambdaRecorder<Unit> { }
        val presenter = createAttachmentsPreviewPresenter(
            room = room,
            mediaPreProcessor = mediaPreProcessor,
            onDoneListener = { onDoneListener() },
        )
        presenter.test {
            skipItems(1)
            val initialState = awaitItem()
            assertThat(initialState.sendActionState).isEqualTo(SendActionState.Idle)
            initialState.textEditorState.setMarkdown(A_CAPTION)
            initialState.eventSink(AttachmentsPreviewEvent.SendAttachment)
            assertThat(awaitItem().sendActionState).isEqualTo(SendActionState.Sending.Processing(displayProgress = false))
            assertThat(awaitItem().sendActionState).isInstanceOf(SendActionState.Sending.ReadyToUpload::class.java)
            assertThat(awaitItem().sendActionState).isInstanceOf(SendActionState.Sending.Uploading::class.java)
            assertThat(awaitItem().sendActionState).isEqualTo(SendActionState.Done)
            sendAudioResult.assertions().isCalledOnce().with(
                any(),
                any(),
                value(A_CAPTION),
                any(),
                any(),
            )
            onDoneListener.assertions().isCalledOnce()
        }
    }

    @Test
    fun `present - send media failure scenario`() = runTest {
        val failure = MediaPreProcessor.Failure(null)
        val sendFileResult =
            lambdaRecorder<File, FileInfo, String?, String?, EventId?, Result<FakeMediaUploadHandler>> { _, _, _, _, _ ->
                Result.failure(failure)
            }
        val onDoneListenerResult = lambdaRecorder<Unit> {}
        val room = FakeJoinedRoom(
            liveTimeline = FakeTimeline().apply {
                sendFileLambda = sendFileResult
            },
        )
        val presenter = createAttachmentsPreviewPresenter(room = room, onDoneListener = onDoneListenerResult)
        presenter.test {
            skipItems(1)
            val initialState = awaitItem()
            assertThat(initialState.sendActionState).isEqualTo(SendActionState.Idle)
            initialState.eventSink(AttachmentsPreviewEvent.SendAttachment)
            assertThat(awaitItem().sendActionState).isEqualTo(SendActionState.Sending.Processing(displayProgress = false))
            assertThat(awaitItem().sendActionState).isEqualTo(SendActionState.Sending.ReadyToUpload(listOf(mediaUploadInfo)))
            assertThat(awaitItem().sendActionState).isEqualTo(SendActionState.Sending.Uploading(listOf(mediaUploadInfo)))
            val failureState = awaitItem()
            assertThat(failureState.sendActionState).isEqualTo(SendActionState.Failure(failure, listOf(mediaUploadInfo)))
            sendFileResult.assertions().isCalledOnce()
            failureState.eventSink(AttachmentsPreviewEvent.CancelAndClearSendState)
            val clearedState = awaitLastSequentialItem()
            assertThat(clearedState.sendActionState).isEqualTo(SendActionState.Sending.ReadyToUpload(listOf(mediaUploadInfo)))
        }
    }

    @Test
    fun `present - dismissing the progress dialog stops media upload`() = runTest {
        val onDoneListenerResult = lambdaRecorder<Unit> {}
        val presenter = createAttachmentsPreviewPresenter(
            room = FakeJoinedRoom(
                liveTimeline = FakeTimeline().apply {
                    sendFileLambda = { _, _, _, _, _ ->
                        Result.success(FakeMediaUploadHandler())
                    }
                }
            ),
            onDoneListener = onDoneListenerResult,
        )
        presenter.test {
            skipItems(1)
            val initialState = awaitItem()
            assertThat(initialState.sendActionState).isEqualTo(SendActionState.Idle)
            initialState.eventSink(AttachmentsPreviewEvent.SendAttachment)
            assertThat(awaitItem().sendActionState).isEqualTo(SendActionState.Sending.Processing(displayProgress = false))
            assertThat(awaitItem().sendActionState).isEqualTo(SendActionState.Sending.ReadyToUpload(listOf(mediaUploadInfo)))
            assertThat(awaitItem().sendActionState).isEqualTo(SendActionState.Sending.Uploading(listOf(mediaUploadInfo)))
            initialState.eventSink(AttachmentsPreviewEvent.CancelAndClearSendState)
            assertThat(awaitItem().sendActionState).isEqualTo(SendActionState.Sending.ReadyToUpload(listOf(mediaUploadInfo)))
            // The sending is cancelled and the state is kept at ReadyToUpload
            ensureAllEventsConsumed()
        }
    }

    @Test
    fun `present - file too large will display error`() = runTest {
        val onDoneListenerResult = lambdaRecorder<Unit> {}

        val localMedia = aLocalMedia(uri = Uri.EMPTY, mediaInfo = anApkMediaInfo())
        val maxUploadSize = 999L // Set a max upload size smaller than the file size

        val presenter = createAttachmentsPreviewPresenter(
            attachments = listOf(Attachment.Media(localMedia)),
            room = FakeJoinedRoom(
                liveTimeline = FakeTimeline().apply {
                    sendFileLambda = { _, _, _, _, _ ->
                        Result.success(FakeMediaUploadHandler())
                    }
                }
            ),
            onDoneListener = onDoneListenerResult,
            mediaOptimizationSelectorPresenterFactory = FakeMediaOptimizationSelectorPresenterFactory {
                MediaOptimizationSelectorState(
                    index = 0,
                    // Set a max upload size smaller than the file size
                    maxUploadSize = AsyncData.Success(maxUploadSize),
                    videoSizeEstimations = AsyncData.Uninitialized,
                    isImageOptimizationEnabled = null,
                    selectedVideoPreset = null,
                    displayMediaSelectorViews = false,
                    displayVideoPresetSelectorDialog = false,
                    eventSink = {},
                )
            }
        )

        presenter.test {
            assertThat(localMedia.info.fileSize).isGreaterThan(maxUploadSize)

            consumeItemsUntilPredicate { it.mediaOptimizationSelectorState.maxUploadSize.isSuccess() }

            assertThat(awaitItem().displayFileTooLargeError).isTrue()
        }
    }

    @Test
    fun `present - video size estimations too large will display error`() = runTest {
        val onDoneListenerResult = lambdaRecorder<Unit> {}

        val localMedia = aLocalMedia(uri = Uri.EMPTY, mediaInfo = aVideoMediaInfo())

        val presenter = createAttachmentsPreviewPresenter(
            attachments = listOf(Attachment.Media(localMedia)),
            room = FakeJoinedRoom(
                liveTimeline = FakeTimeline().apply {
                    sendFileLambda = { _, _, _, _, _ ->
                        Result.success(FakeMediaUploadHandler())
                    }
                }
            ),
            onDoneListener = onDoneListenerResult,
            mediaOptimizationSelectorPresenterFactory = FakeMediaOptimizationSelectorPresenterFactory {
                MediaOptimizationSelectorState(
                    index = 0,
                    // Set a max upload size smaller than the file size
                    maxUploadSize = AsyncData.Success(Long.MAX_VALUE),
                    videoSizeEstimations = AsyncData.Success(
                        persistentListOf(
                            VideoUploadEstimation(
                                preset = VideoCompressionPreset.LOW,
                                // The important field is canUpload, it will normally be based on the sizeInBytes
                                canUpload = false,
                                sizeInBytes = 0L,
                            ),
                            VideoUploadEstimation(
                                preset = VideoCompressionPreset.STANDARD,
                                canUpload = false,
                                sizeInBytes = 0L,
                            ),
                            VideoUploadEstimation(
                                preset = VideoCompressionPreset.HIGH,
                                canUpload = false,
                                sizeInBytes = 0L,
                            ),
                        )
                    ),
                    isImageOptimizationEnabled = null,
                    selectedVideoPreset = null,
                    displayMediaSelectorViews = false,
                    displayVideoPresetSelectorDialog = false,
                    eventSink = {},
                )
            }
        )

        presenter.test {
            consumeItemsUntilPredicate {
                it.mediaOptimizationSelectorState.maxUploadSize.isSuccess() &&
                    it.mediaOptimizationSelectorState.videoSizeEstimations.dataOrNull()?.isNotEmpty() == true
            }

            assertThat(awaitItem().displayFileTooLargeError).isTrue()
        }
    }

    @Test
    fun `present - applying image edits updates the attachment`() = runTest {
        val editedUri = Uri.parse("file:///tmp/edited.jpeg")
        val presenter = createAttachmentsPreviewPresenter(
            displayMediaQualitySelectorViews = true,
            attachmentImageEditor = FakeAttachmentImageEditor { _ ->
                Result.success(
                    EditedLocalMedia(
                        localMedia = aLocalMedia(uri = editedUri),
                        file = File("/tmp/edited.jpeg"),
                    )
                )
            }
        )

        presenter.test {
            skipItems(1)
            val initialState = awaitItem()
            initialState.eventSink(AttachmentsPreviewEvent.OpenImageEditor)
            val editorState = consumeItemsUntilPredicate { it.imageEditorState != null }.last()
            assertThat(editorState.imageEditorState).isNotNull()

            editorState.eventSink(AttachmentsPreviewEvent.RotateImageToTheLeft)
            val rotatedState = consumeItemsUntilPredicate { it.imageEditorState?.edits?.rotationQuarterTurns == 3 }.last()
            assertThat(rotatedState.imageEditorState?.edits?.rotationQuarterTurns).isEqualTo(3)

            rotatedState.eventSink(AttachmentsPreviewEvent.ApplyImageEdits)
            assertThat(consumeItemsUntilPredicate { it.isApplyingImageEdits }.last().isApplyingImageEdits).isTrue()
            // The view reports the edited file on screen; the editor only closes once it has.
            rotatedState.eventSink(AttachmentsPreviewEvent.MediaDisplayed(editedUri))

            val appliedState = consumeItemsUntilPredicate { it.imageEditorState == null }.last()
            assertThat((appliedState.attachments.first() as Attachment.Media).localMedia.uri).isEqualTo(editedUri)
            assertThat(appliedState.isApplyingImageEdits).isFalse()
        }
    }

    @Test
    fun `present - the editor hands over even if the preview never reports the edited file`() = runTest {
        val presenter = createAttachmentsPreviewPresenter(displayMediaQualitySelectorViews = true)

        presenter.test {
            skipItems(1)
            val initialState = awaitItem()
            initialState.eventSink(AttachmentsPreviewEvent.OpenImageEditor)
            val editorState = consumeItemsUntilPredicate { it.imageEditorState != null }.last()
            editorState.eventSink(AttachmentsPreviewEvent.RotateImageToTheLeft)
            val rotatedState = consumeItemsUntilPredicate { it.imageEditorState?.edits?.hasChanges == true }.last()

            rotatedState.eventSink(AttachmentsPreviewEvent.ApplyImageEdits)
            // No MediaDisplayed ever arrives: a load that fails must not strand the user in the editor.
            advanceUntilIdle()

            assertThat(awaitLastSequentialItem().imageEditorState).isNull()
        }
    }

    @Test
    fun `present - reopening image editor keeps original media and previous edits`() = runTest {
        val editedUri = Uri.parse("file:///tmp/edited.jpeg")
        val originalLocalMedia = aLocalMedia(uri = mockMediaUrl)
        val cropRect = NormalizedCropRect(
            left = 0.2f,
            top = 0.15f,
            right = 0.85f,
            bottom = 0.9f,
        )
        val presenter = createAttachmentsPreviewPresenter(
            attachments = listOf(Attachment.Media(originalLocalMedia)),
            displayMediaQualitySelectorViews = true,
            attachmentImageEditor = FakeAttachmentImageEditor { _ ->
                Result.success(
                    EditedLocalMedia(
                        localMedia = aLocalMedia(uri = editedUri),
                        file = File("/tmp/edited.jpeg"),
                    )
                )
            }
        )

        presenter.test {
            val initialState = awaitItem()
            initialState.eventSink(AttachmentsPreviewEvent.OpenImageEditor)
            val editorState = consumeItemsUntilPredicate { it.imageEditorState != null }.last()

            editorState.eventSink(AttachmentsPreviewEvent.UpdateImageCropRect(cropRect))
            val croppedState = consumeItemsUntilPredicate { it.imageEditorState?.edits?.cropRect == cropRect }.last()
            croppedState.eventSink(AttachmentsPreviewEvent.RotateImageToTheLeft)
            val rotatedState = consumeItemsUntilPredicate { it.imageEditorState?.edits?.rotationQuarterTurns == 3 }.last()
            rotatedState.eventSink(AttachmentsPreviewEvent.FlipImageHorizontally)
            val flippedHorizontallyState = consumeItemsUntilPredicate {
                it.imageEditorState?.edits?.isFlippedHorizontally == true
            }.last()
            flippedHorizontallyState.eventSink(AttachmentsPreviewEvent.FlipImageVertically)
            val flippedState = consumeItemsUntilPredicate { it.imageEditorState?.edits?.isFlippedVertically == true }.last()
            flippedState.eventSink(AttachmentsPreviewEvent.ApplyImageEdits)

            val appliedState = consumeItemsUntilPredicate { !it.isApplyingImageEdits && it.imageEditorState == null }.last()
            assertThat((appliedState.attachments.first() as Attachment.Media).localMedia.uri).isEqualTo(editedUri)

            appliedState.eventSink(AttachmentsPreviewEvent.OpenImageEditor)
            val reopenedEditor = consumeItemsUntilPredicate { it.imageEditorState != null }.last().imageEditorState!!
            assertThat(reopenedEditor.localMedia.uri).isEqualTo(originalLocalMedia.uri)
            val rotatedCropRect = NormalizedCropRect(
                left = cropRect.top,
                top = 1f - cropRect.right,
                right = cropRect.bottom,
                bottom = 1f - cropRect.left,
            )
            val flippedCropRect = NormalizedCropRect(
                left = 1f - rotatedCropRect.right,
                top = 1f - rotatedCropRect.bottom,
                right = 1f - rotatedCropRect.left,
                bottom = 1f - rotatedCropRect.top,
            )
            reopenedEditor.edits.cropRect.assertIsSimilarTo(flippedCropRect)
            assertThat(reopenedEditor.edits.rotationQuarterTurns).isEqualTo(3)
            assertThat(reopenedEditor.edits.rotationDegrees).isEqualTo(270)
            assertThat(reopenedEditor.edits.isFlippedHorizontally).isTrue()
            assertThat(reopenedEditor.edits.isFlippedVertically).isTrue()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `present - image editor flip events update edits`() = runTest {
        val presenter = createAttachmentsPreviewPresenter(displayMediaQualitySelectorViews = true)

        presenter.test {
            val initialState = awaitItem()
            initialState.eventSink(AttachmentsPreviewEvent.OpenImageEditor)
            val editorState = consumeItemsUntilPredicate { it.imageEditorState != null }.last()

            editorState.eventSink(AttachmentsPreviewEvent.FlipImageHorizontally)
            val flippedHorizontallyState = consumeItemsUntilPredicate {
                it.imageEditorState?.edits?.isFlippedHorizontally == true
            }.last()
            assertThat(flippedHorizontallyState.imageEditorState?.edits?.isFlippedHorizontally).isTrue()

            flippedHorizontallyState.eventSink(AttachmentsPreviewEvent.FlipImageVertically)
            val flippedState = consumeItemsUntilPredicate { it.imageEditorState?.edits?.isFlippedVertically == true }.last()
            assertThat(flippedState.imageEditorState?.edits?.isFlippedVertically).isTrue()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `present - sendAsFile attachment is pre-processed without image compression`() = runTest {
        // Even though the user has enabled "Optimize media quality" globally, picking the file
        // through the Files picker (sendAsFile = true) must skip compression. Regression test
        // for https://github.com/element-hq/element-x-android/issues/6365
        val mediaPreProcessor = FakeMediaPreProcessor()
        val presenter = createAttachmentsPreviewPresenter(
            attachments = listOf(
                Attachment.Media(
                    localMedia = aLocalMedia(mockMediaUrl, anImageMediaInfo()),
                    sendAsFile = true,
                )
            ),
            mediaPreProcessor = mediaPreProcessor,
            // Selector views are hidden in the sendAsFile flow, which triggers the auto pre-process path.
            displayMediaQualitySelectorViews = false,
            mediaOptimizationConfigProvider = FakeMediaOptimizationConfigProvider(
                config = MediaOptimizationConfig(
                    compressImages = false,
                    videoCompressionPreset = VideoCompressionPreset.HIGH,
                )
            ),
        )

        presenter.test {
            consumeItemsUntilPredicate { mediaPreProcessor.processCallCount > 0 }
            assertThat(mediaPreProcessor.lastMediaOptimizationConfig).isEqualTo(
                MediaOptimizationConfig(
                    compressImages = false,
                    videoCompressionPreset = VideoCompressionPreset.HIGH,
                )
            )
        }
    }

    @Test
    fun `present - applying image edits keeps sendAsFile`() = runTest {
        // The editor must not turn a Files-picker attachment back into a compressible one.
        // Regression test for https://github.com/element-hq/element-x-android/issues/6365
        val presenter = createAttachmentsPreviewPresenter(
            attachments = listOf(
                Attachment.Media(
                    localMedia = aLocalMedia(mockMediaUrl, anImageMediaInfo()),
                    sendAsFile = true,
                )
            ),
            displayMediaQualitySelectorViews = true,
        )

        presenter.test {
            skipItems(1)
            val initialState = awaitItem()
            initialState.eventSink(AttachmentsPreviewEvent.OpenImageEditor)
            val editorState = consumeItemsUntilPredicate { it.imageEditorState != null }.last()
            editorState.eventSink(AttachmentsPreviewEvent.RotateImageToTheLeft)
            val rotatedState = consumeItemsUntilPredicate { it.imageEditorState?.edits?.hasChanges == true }.last()

            rotatedState.eventSink(AttachmentsPreviewEvent.ApplyImageEdits)
            val applied = consumeItemsUntilPredicate { it.imageEditorState == null && !it.isApplyingImageEdits }
            assertThat(applied.any { it.isApplyingImageEdits }).isTrue()
            assertThat((applied.last().attachments.first() as Attachment.Media).sendAsFile).isTrue()
        }
    }

    @Test
    fun `present - confirming the image editor without changes keeps sendAsFile`() = runTest {
        val presenter = createAttachmentsPreviewPresenter(
            attachments = listOf(
                Attachment.Media(
                    localMedia = aLocalMedia(mockMediaUrl, anImageMediaInfo()),
                    sendAsFile = true,
                )
            ),
            displayMediaQualitySelectorViews = true,
        )

        presenter.test {
            skipItems(1)
            val initialState = awaitItem()
            initialState.eventSink(AttachmentsPreviewEvent.OpenImageEditor)
            val editorState = consumeItemsUntilPredicate { it.imageEditorState != null }.last()

            editorState.eventSink(AttachmentsPreviewEvent.ApplyImageEdits)

            val appliedState = consumeItemsUntilPredicate { it.imageEditorState == null }.last()
            assertThat(appliedState.imageEditorState).isNull()
            assertThat((appliedState.attachments.first() as Attachment.Media).sendAsFile).isTrue()
        }
    }

    @Test
    fun `present - sending edited media keeps the edited file available until upload starts`() = runTest {
        val editedFile = createTempFile(suffix = ".jpeg").toFile().apply {
            writeText("edited-media")
        }
        val sendFileResult =
            lambdaRecorder<File, FileInfo, String?, String?, EventId?, Result<FakeMediaUploadHandler>> { file, _, _, _, _ ->
                assertThat(file.exists()).isTrue()
                Result.success(FakeMediaUploadHandler())
            }
        val room = FakeJoinedRoom(
            liveTimeline = FakeTimeline().apply {
                sendFileLambda = sendFileResult
            },
        )
        val presenter = createAttachmentsPreviewPresenter(
            room = room,
            displayMediaQualitySelectorViews = true,
            onDoneListener = OnDoneListener {},
            mediaPreProcessor = FakeMediaPreProcessor().apply {
                givenResult(
                    Result.success(
                        MediaUploadInfo.AnyFile(
                            file = editedFile,
                            fileInfo = FileInfo(
                                mimetype = MimeTypes.Jpeg,
                                size = editedFile.length(),
                                thumbnailInfo = null,
                                thumbnailSource = null,
                            )
                        )
                    )
                )
            },
            attachmentImageEditor = FakeAttachmentImageEditor { _ ->
                Result.success(
                    EditedLocalMedia(
                        localMedia = aLocalMedia(uri = editedFile.toUri()),
                        file = editedFile,
                    )
                )
            }
        )

        presenter.test {
            val initialState = awaitItem()
            initialState.eventSink(AttachmentsPreviewEvent.OpenImageEditor)
            val editorState = consumeItemsUntilPredicate { it.imageEditorState != null }.last()

            editorState.eventSink(AttachmentsPreviewEvent.ApplyImageEdits)
            val appliedState = consumeItemsUntilPredicate { !it.isApplyingImageEdits && it.imageEditorState == null }.last()

            appliedState.eventSink(AttachmentsPreviewEvent.SendAttachment)
            consumeItemsUntilPredicate { it.sendActionState == SendActionState.Done }

            sendFileResult.assertions().isCalledOnce()
        }
    }

    @Test
    fun `present - image with generic mime type and png extension is still editable`() = runTest {
        val localMedia = aLocalMedia(
            uri = mockMediaUrl,
            mediaInfo = anImageMediaInfo().copy(
                mimeType = MimeTypes.OctetStream,
                filename = "Screenshot.png",
                fileExtension = "png",
            ),
        )
        val presenter = createAttachmentsPreviewPresenter(
            attachments = listOf(Attachment.Media(localMedia)),
        )
        presenter.test {
            skipItems(1)
            val initialState = awaitItem()
            assertThat(initialState.canEditImage).isTrue()

            initialState.eventSink(AttachmentsPreviewEvent.OpenImageEditor)
            val editorState = consumeItemsUntilPredicate { it.imageEditorState != null }.last()
            assertThat(editorState.imageEditorState).isNotNull()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `present - image can still be edited when editor can decode it despite generic media info`() = runTest {
        val localMedia = aLocalMedia(
            uri = mockMediaUrl,
            mediaInfo = anImageMediaInfo().copy(
                mimeType = MimeTypes.OctetStream,
                filename = "",
                fileExtension = "",
            ),
        )
        val presenter = createAttachmentsPreviewPresenter(
            attachments = listOf(Attachment.Media(localMedia)),
            attachmentImageEditor = FakeAttachmentImageEditor(
                canEditResult = true,
            ) {
                Result.success(
                    EditedLocalMedia(
                        localMedia = localMedia.copy(uri = Uri.parse("file:///tmp/decoded.jpeg")),
                        file = File("/tmp/decoded.jpeg"),
                    )
                )
            }
        )

        presenter.test {
            val initialState = consumeItemsUntilPredicate { it.canEditImage }.last()
            assertThat(initialState.canEditImage).isTrue()

            initialState.eventSink(AttachmentsPreviewEvent.OpenImageEditor)
            val editorState = consumeItemsUntilPredicate { it.imageEditorState != null }.last()
            assertThat(editorState.imageEditorState).isNotNull()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `present - sendAsFile video is pre-processed with best fitting preset`() = runTest {
        val mediaPreProcessor = FakeMediaPreProcessor()
        val presenter = createAttachmentsPreviewPresenter(
            attachments = listOf(
                Attachment.Media(
                    localMedia = aLocalMedia(mockMediaUrl, aVideoMediaInfo()),
                    sendAsFile = true,
                )
            ),
            mediaPreProcessor = mediaPreProcessor,
            // Selector views are hidden in the sendAsFile flow, which triggers the auto pre-process path.
            displayMediaQualitySelectorViews = false,
            mediaOptimizationSelectorPresenterFactory = FakeMediaOptimizationSelectorPresenterFactory {
                MediaOptimizationSelectorState(
                    index = 0,
                    maxUploadSize = AsyncData.Success(250_000_000L),
                    videoSizeEstimations = AsyncData.Success(
                        persistentListOf(
                            VideoUploadEstimation(VideoCompressionPreset.HIGH, sizeInBytes = 513_216_000L, canUpload = false),
                            VideoUploadEstimation(VideoCompressionPreset.STANDARD, sizeInBytes = 228_096_000L, canUpload = true),
                            VideoUploadEstimation(VideoCompressionPreset.LOW, sizeInBytes = 57_024_000L, canUpload = true),
                        )
                    ),
                    isImageOptimizationEnabled = false,
                    selectedVideoPreset = VideoCompressionPreset.STANDARD,
                    displayMediaSelectorViews = false,
                    displayVideoPresetSelectorDialog = false,
                    eventSink = {},
                )
            },
            mediaOptimizationConfigProvider = FakeMediaOptimizationConfigProvider(
                config = MediaOptimizationConfig(
                    compressImages = true,
                    videoCompressionPreset = VideoCompressionPreset.LOW,
                )
            ),
        )

        presenter.test {
            consumeItemsUntilPredicate { mediaPreProcessor.processCallCount > 0 }
            assertThat(mediaPreProcessor.lastMediaOptimizationConfig).isEqualTo(
                MediaOptimizationConfig(
                    compressImages = false,
                    videoCompressionPreset = VideoCompressionPreset.STANDARD,
                )
            )
        }
    }

    @Test
    fun `present - sending gallery after image edits restarts preprocessing`() = runTest {
        val sendGalleryResult =
            lambdaRecorder<List<GalleryItemInfo>, String?, String?, EventId?, Result<FakeMediaUploadHandler>> { _, _, _, _ ->
                Result.success(FakeMediaUploadHandler())
            }
        val firstLocalMedia = aLocalMedia(uri = Uri.parse("file:///tmp/original-1.jpeg"))
        val secondLocalMedia = aLocalMedia(uri = Uri.parse("file:///tmp/original-2.jpeg"))
        val editedUri = Uri.parse("file:///tmp/edited-1.jpeg")
        val onDoneListener = lambdaRecorder<Unit> { }
        val presenter = createAttachmentsPreviewPresenter(
            room = FakeJoinedRoom(
                liveTimeline = FakeTimeline().apply {
                    sendGalleryLambda = sendGalleryResult
                },
            ),
            attachments = persistentListOf(
                aMediaAttachment(firstLocalMedia),
                aMediaAttachment(secondLocalMedia),
            ),
            displayMediaQualitySelectorViews = false,
            attachmentImageEditor = FakeAttachmentImageEditor { _ ->
                Result.success(
                    EditedLocalMedia(
                        localMedia = firstLocalMedia.copy(uri = editedUri),
                        file = File("/tmp/edited-1.jpeg"),
                    )
                )
            },
            onDoneListener = OnDoneListener { onDoneListener() },
        )

        presenter.test {
            val initialState = awaitItem()
            initialState.eventSink(AttachmentsPreviewEvent.OpenImageEditor)
            val editorState = consumeItemsUntilPredicate { it.imageEditorState != null }.last()

            editorState.eventSink(AttachmentsPreviewEvent.ApplyImageEdits)
            val appliedState = consumeItemsUntilPredicate { !it.isApplyingImageEdits && it.imageEditorState == null }.last()

            appliedState.eventSink(AttachmentsPreviewEvent.SendAttachment)
            consumeItemsUntilPredicate { it.sendActionState == SendActionState.Done }

            sendGalleryResult.assertions().isCalledOnce()
            onDoneListener.assertions().isCalledOnce()
        }
    }

    /** A pre-processor that writes a real file into the directory it is given. */
    private fun aFilePreProcessor(onFileCreated: (File) -> Unit) = FakeMediaPreProcessor(
        processLambda = { into ->
            val file = into.newFileNamed("photo.jpg").apply { writeText("bytes") }
            onFileCreated(file)
            Result.success(
                MediaUploadInfo.AnyFile(
                    file = file,
                    fileInfo = FileInfo(
                        mimetype = MimeTypes.Jpeg,
                        size = file.length(),
                        thumbnailInfo = null,
                        thumbnailSource = null,
                    ),
                )
            )
        },
    )

    private fun TestScope.createAttachmentsPreviewPresenter(
        attachments: List<Attachment> = listOf(
            aMediaAttachment(
                aLocalMedia(
                    uri = mockMediaUrl,
                )
            ),
        ),
        room: JoinedRoom = FakeJoinedRoom(),
        timelineMode: Timeline.Mode = Timeline.Mode.Live,
        mentionLinkBuilder: MentionLinkBuilder = FakeMentionLinkBuilder(),
        mediaPreProcessor: MediaPreProcessor = FakeMediaPreProcessor(),
        onDoneListener: OnDoneListener = OnDoneListener { lambdaError() },
        displayMediaQualitySelectorViews: Boolean = false,
        mediaOptimizationSelectorPresenterFactory: FakeMediaOptimizationSelectorPresenterFactory = FakeMediaOptimizationSelectorPresenterFactory(
            fakePresenter = {
                MediaOptimizationSelectorState(
                    index = 0,
                    maxUploadSize = AsyncData.Uninitialized,
                    videoSizeEstimations = AsyncData.Uninitialized,
                    isImageOptimizationEnabled = null,
                    selectedVideoPreset = null,
                    displayMediaSelectorViews = displayMediaQualitySelectorViews,
                    displayVideoPresetSelectorDialog = false,
                    eventSink = {},
                )
            }
        ),
        mediaOptimizationConfigProvider: FakeMediaOptimizationConfigProvider = FakeMediaOptimizationConfigProvider(),
        attachmentImageEditor: AttachmentImageEditor = FakeAttachmentImageEditor { _ ->
            val localMediaResult = (attachments.first() as? Attachment.Media)?.localMedia?.copy(uri = Uri.parse("file:///tmp/default-edited.jpeg"))
            if (localMediaResult != null) {
                Result.success(
                    EditedLocalMedia(
                        localMedia = localMediaResult,
                        file = File("/tmp/default-edited.jpeg"),
                    )
                )
            } else {
                Result.failure(IllegalStateException("Check test values"))
            }
        },
        videoCompressionPresetSelector: VideoCompressionPresetSelector = VideoCompressionPresetSelector(),
        outgoingFiles: OutgoingFiles = OutgoingFiles(temporaryFolder.root),
        temporaryUriDeleter: TemporaryUriDeleter = FakeTemporaryUriDeleter {},
    ): AttachmentsPreviewPresenter {
        return AttachmentsPreviewPresenter(
            attachments = attachments.toImmutableList(),
            onDoneListener = onDoneListener,
            mediaSenderFactory = MediaSenderFactory { mode ->
                DefaultMediaSender(
                    preProcessor = mediaPreProcessor,
                    room = room,
                    timelineMode = mode,
                    outgoingFiles = OutgoingFiles(temporaryFolder.root),
                    mediaOptimizationConfigProvider = {
                        MediaOptimizationConfig(compressImages = true, videoCompressionPreset = VideoCompressionPreset.STANDARD)
                    }
                )
            },
            mentionLinkBuilder = mentionLinkBuilder,
            outgoingFiles = outgoingFiles,
            temporaryUriDeleter = temporaryUriDeleter,
            attachmentImageEditor = attachmentImageEditor,
            sessionCoroutineScope = this,
            dispatchers = testCoroutineDispatchers(),
            mediaOptimizationSelectorPresenterFactory = mediaOptimizationSelectorPresenterFactory,
            videoCompressionPresetSelector = videoCompressionPresetSelector,
            timelineMode = timelineMode,
            inReplyToEventId = null,
            mediaOptimizationConfigProvider = mediaOptimizationConfigProvider,
        )
    }

    @Test
    fun `present - markup does not open and reports an error when the image cannot be decoded`() = runTest {
        val presenter = createAttachmentsPreviewPresenter(
            attachmentImageEditor = FakeAttachmentImageEditor(
                renderForMarkupResult = { null },
                result = { lambdaError() },
            ),
        )

        presenter.test {
            skipItems(1)
            val initialState = awaitItem()

            initialState.eventSink(AttachmentsPreviewEvent.OpenMarkup)
            advanceUntilIdle()

            val failed = awaitLastSequentialItem()
            assertThat(failed.markupState).isNull()
            assertThat(failed.displayImageEditError).isTrue()
        }
    }

    @Test
    fun `present - pre-processing still runs when markup fails to open`() = runTest {
        val mediaPreProcessor = FakeMediaPreProcessor()
        val presenter = createAttachmentsPreviewPresenter(
            mediaPreProcessor = mediaPreProcessor,
            attachmentImageEditor = FakeAttachmentImageEditor(
                renderForMarkupResult = { null },
                result = { lambdaError() },
            ),
        )

        presenter.test {
            skipItems(1)
            val initialState = awaitItem()

            initialState.eventSink(AttachmentsPreviewEvent.OpenMarkup)
            advanceUntilIdle()

            assertThat(awaitLastSequentialItem().markupState).isNull()
            assertThat(mediaPreProcessor.processCallCount).isGreaterThan(0)
        }
    }

    @Test
    fun `present - opening markup exposes the edited media and resumes stored strokes`() = runTest {
        val presenter = createAttachmentsPreviewPresenter()

        presenter.test {
            skipItems(1)
            val initialState = awaitItem()
            assertThat(initialState.markupState).isNull()

            initialState.eventSink(AttachmentsPreviewEvent.OpenMarkup)

            val markupOpen = consumeItemsUntilPredicate { it.markupState != null }.last()
            assertThat(markupOpen.markupState).isNotNull()
            assertThat(markupOpen.markupState?.markupState?.strokes).isEmpty()

            markupOpen.eventSink(AttachmentsPreviewEvent.CloseMarkup)
            assertThat(awaitItem().markupState).isNull()
        }
    }

    @Test
    fun `present - edits land on the attachment the editor was opened on, not the one swiped to`() = runTest {
        val editedUri = Uri.parse("file:///tmp/edited-first.jpeg")
        val secondUri = Uri.parse("file:///tmp/second.jpeg")
        val openGate = CompletableDeferred<Unit>()
        val presenter = createAttachmentsPreviewPresenter(
            attachments = listOf(
                Attachment.Media(aLocalMedia(uri = Uri.parse("file:///tmp/first.jpeg"))),
                Attachment.Media(aLocalMedia(uri = secondUri)),
            ),
            attachmentImageEditor = FakeAttachmentImageEditor(
                normalizedSizeResult = {
                    openGate.await()
                    IntSize(4000, 3000)
                },
                result = {
                    Result.success(
                        EditedLocalMedia(
                            localMedia = aLocalMedia(uri = editedUri),
                            file = File("/tmp/edited-first.jpeg"),
                        )
                    )
                },
            ),
        )

        presenter.test {
            val initialState = consumeItemsUntilPredicate { it.canEditImage }.last()
            initialState.eventSink(AttachmentsPreviewEvent.OpenImageEditor)
            // The size is still being read, so the pager can still move on underneath.
            initialState.eventSink(AttachmentsPreviewEvent.SetCurrentCarouselIndex(1))
            val swiped = consumeItemsUntilPredicate { it.currentIndex == 1 }.last()
            assertThat(swiped.editorSession).isNull()

            openGate.complete(Unit)
            val editorOpen = consumeItemsUntilPredicate { it.imageEditorState != null }.last()
            // It opened on the attachment that was showing when it was tapped, not the one now.
            assertThat(editorOpen.editorSession?.index).isEqualTo(0)
            editorOpen.eventSink(
                AttachmentsPreviewEvent.UpdateImageCropRect(
                    NormalizedCropRect(left = 0f, top = 0f, right = 0.5f, bottom = 0.5f)
                )
            )
            val cropped = consumeItemsUntilPredicate { it.imageEditorState?.edits?.hasChanges == true }.last()
            cropped.eventSink(AttachmentsPreviewEvent.ApplyImageEdits)

            val applied = consumeItemsUntilPredicate { it.editorSession == null && it.isApplyingImageEdits.not() }.last()
            assertThat((applied.attachments[0] as Attachment.Media).localMedia.uri).isEqualTo(editedUri)
            assertThat((applied.attachments[1] as Attachment.Media).localMedia.uri).isEqualTo(secondUri)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `present - exporting edits keeps the full resolution when image optimisation is off`() = runTest {
        val compressFlags = mutableListOf<Boolean>()
        val presenter = createAttachmentsPreviewPresenter(
            mediaOptimizationConfigProvider = FakeMediaOptimizationConfigProvider(
                config = MediaOptimizationConfig(
                    compressImages = false,
                    videoCompressionPreset = VideoCompressionPreset.STANDARD,
                )
            ),
            attachmentImageEditor = FakeAttachmentImageEditor(
                onExport = { _, compressImages -> compressFlags += compressImages },
                result = {
                    Result.success(
                        EditedLocalMedia(
                            localMedia = aLocalMedia(uri = Uri.parse("file:///tmp/edited.jpeg")),
                            file = File("/tmp/edited.jpeg"),
                        )
                    )
                },
            ),
        )

        presenter.test {
            val initialState = consumeItemsUntilPredicate { it.canEditImage }.last()
            initialState.eventSink(AttachmentsPreviewEvent.OpenImageEditor)
            val editorOpen = consumeItemsUntilPredicate { it.imageEditorState != null }.last()
            editorOpen.eventSink(
                AttachmentsPreviewEvent.UpdateImageCropRect(
                    NormalizedCropRect(left = 0f, top = 0f, right = 0.5f, bottom = 0.5f)
                )
            )
            val cropped = consumeItemsUntilPredicate { it.imageEditorState?.edits?.hasChanges == true }.last()
            cropped.eventSink(AttachmentsPreviewEvent.ApplyImageEdits)

            consumeItemsUntilPredicate { compressFlags.isNotEmpty() }
            assertThat(compressFlags).containsExactly(false)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `present - applying markup exports the strokes and swaps the attachment`() = runTest {
        val editedUri = Uri.parse("file:///tmp/marked.jpeg")
        val exportedEdits = mutableListOf<AttachmentImageEdits>()
        val presenter = createAttachmentsPreviewPresenter(
            attachmentImageEditor = FakeAttachmentImageEditor(
                onExport = { edits, _ -> exportedEdits += edits },
                result = {
                    Result.success(
                        EditedLocalMedia(
                            localMedia = aLocalMedia(uri = editedUri),
                            file = File("/tmp/marked.jpeg"),
                        )
                    )
                },
            ),
        )

        presenter.test {
            skipItems(1)
            val initialState = awaitItem()
            initialState.eventSink(AttachmentsPreviewEvent.OpenMarkup)

            val markupOpen = consumeItemsUntilPredicate { it.markupState != null }.last()
            markupOpen.markupState!!.markupState.commitForTest(
                MarkupStroke(
                    points = listOf(Offset(0.1f, 0.1f), Offset(0.2f, 0.2f)),
                    tool = MarkupTool.Pen(Color.Red),
                    width = 0.01f,
                )
            )
            markupOpen.eventSink(AttachmentsPreviewEvent.ApplyMarkup)

            assertThat(awaitItem().isApplyingImageEdits).isTrue()
            markupOpen.eventSink(AttachmentsPreviewEvent.MediaDisplayed(editedUri))

            val applied = consumeItemsUntilPredicate { it.markupState == null }.last()
            assertThat((applied.attachments.first() as Attachment.Media).localMedia.uri).isEqualTo(editedUri)
            assertThat(exportedEdits.single().strokes).hasSize(1)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `present - clearing strokes on a second visit can be committed`() = runTest {
        val exportedEdits = mutableListOf<AttachmentImageEdits>()
        val presenter = createAttachmentsPreviewPresenter(
            attachmentImageEditor = FakeAttachmentImageEditor(
                onExport = { edits, _ -> exportedEdits += edits },
                result = {
                    Result.success(
                        EditedLocalMedia(
                            localMedia = aLocalMedia(uri = Uri.parse("file:///tmp/marked.jpeg")),
                            file = File("/tmp/marked.jpeg"),
                        )
                    )
                },
            ),
        )

        presenter.test {
            skipItems(1)
            awaitItem().eventSink(AttachmentsPreviewEvent.OpenMarkup)

            // First visit: draw and commit. Opening is async, so wait for the state it produces.
            var firstVisit = awaitItem()
            while (firstVisit.markupState == null) firstVisit = awaitItem()
            firstVisit.markupState!!.markupState.commitForTest(
                MarkupStroke(
                    points = listOf(Offset(0.1f, 0.1f), Offset(0.2f, 0.2f)),
                    tool = MarkupTool.Pen(Color.Red),
                    width = 0.01f,
                )
            )
            firstVisit.eventSink(AttachmentsPreviewEvent.ApplyMarkup)
            val afterFirst = consumeItemsUntilPredicate { it.markupState == null && !it.isApplyingImageEdits }.last()
            assertThat(exportedEdits.single().strokes).hasSize(1)

            // Second visit: the stroke comes back, and clearing it is a change worth committing.
            afterFirst.eventSink(AttachmentsPreviewEvent.OpenMarkup)
            var secondVisit = awaitItem()
            while (secondVisit.markupState == null) secondVisit = awaitItem()
            val markup = secondVisit.markupState!!
            assertThat(markup.markupState.strokes).hasSize(1)
            assertThat(markup.hasChanges).isFalse()

            markup.markupState.clear()
            assertThat(markup.hasChanges).isTrue()

            secondVisit.eventSink(AttachmentsPreviewEvent.ApplyMarkup)
            var cleared = awaitItem()
            while (cleared.markupState != null) cleared = awaitItem()
            // Nothing left to apply, so the original comes back without a second export.
            assertThat(exportedEdits).hasSize(1)
            assertThat((cleared.attachments.first() as Attachment.Media).localMedia.uri).isEqualTo(mockMediaUrl)
            cancelAndIgnoreRemainingEvents()
        }
    }

    private class FakeAttachmentImageEditor(
        private val canEditResult: Boolean = true,
        private val normalizedSizeResult: suspend () -> IntSize? = { IntSize(4000, 3000) },
        private val renderForMarkupResult: suspend () -> ImageBitmap? = { A_MARKUP_IMAGE },
        private val onExport: (edits: AttachmentImageEdits, compressImages: Boolean) -> Unit = { _, _ -> },
        private val result: (into: TempDirectory) -> Result<EditedLocalMedia>,
    ) : AttachmentImageEditor {
        override suspend fun canEdit(localMedia: LocalMedia): Boolean {
            return canEditResult
        }

        override suspend fun normalizedSize(localMedia: LocalMedia): IntSize? {
            return normalizedSizeResult()
        }

        override suspend fun renderForMarkup(localMedia: LocalMedia, edits: AttachmentImageEdits): ImageBitmap? {
            return renderForMarkupResult()
        }

        override suspend fun renderOriginal(localMedia: LocalMedia): ImageBitmap? {
            return null
        }

        override suspend fun exportEdits(
            localMedia: LocalMedia,
            edits: AttachmentImageEdits,
            compressImages: Boolean,
            into: TempDirectory,
        ): Result<EditedLocalMedia> {
            onExport(edits, compressImages)
            return result(into)
        }
    }

    private val mediaUploadInfo = MediaUploadInfo.AnyFile(
        File("test"),
        FileInfo(
            mimetype = MimeTypes.Any,
            size = 999L,
            thumbnailInfo = null,
            thumbnailSource = null,
        )
    )
}
