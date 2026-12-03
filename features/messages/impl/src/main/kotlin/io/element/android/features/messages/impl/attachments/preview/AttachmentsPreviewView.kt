/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.attachments.preview

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.unit.dp
import io.element.android.compound.theme.ElementTheme
import io.element.android.compound.tokens.generated.CompoundIcons
import io.element.android.features.messages.impl.R
import io.element.android.features.messages.impl.attachments.Attachment
import io.element.android.features.messages.impl.attachments.preview.error.sendAttachmentError
import io.element.android.features.messages.impl.attachments.preview.imageeditor.AttachmentImageEditorView
import io.element.android.features.messages.impl.attachments.preview.markup.AttachmentMarkupView
import io.element.android.features.messages.impl.attachments.video.MediaOptimizationSelectorEvent
import io.element.android.features.messages.impl.attachments.video.MediaOptimizationSelectorState
import io.element.android.features.messages.impl.attachments.video.VideoUploadEstimation
import io.element.android.libraries.core.bool.orFalse
import io.element.android.libraries.core.mimetype.MimeTypes.isMimeTypeVideo
import io.element.android.libraries.designsystem.components.ProgressDialog
import io.element.android.libraries.designsystem.components.ProgressDialogType
import io.element.android.libraries.designsystem.components.button.BackButton
import io.element.android.libraries.designsystem.components.dialogs.AlertDialog
import io.element.android.libraries.designsystem.components.dialogs.ListDialog
import io.element.android.libraries.designsystem.components.dialogs.RetryDialog
import io.element.android.libraries.designsystem.components.list.ListItemContent
import io.element.android.libraries.designsystem.modifiers.niceClickable
import io.element.android.libraries.designsystem.preview.ElementPreview
import io.element.android.libraries.designsystem.preview.ElementPreviewDark
import io.element.android.libraries.designsystem.preview.PreviewsDayNight
import io.element.android.libraries.designsystem.theme.components.Icon
import io.element.android.libraries.designsystem.theme.components.IconButton
import io.element.android.libraries.designsystem.theme.components.ListItem
import io.element.android.libraries.designsystem.theme.components.Scaffold
import io.element.android.libraries.designsystem.theme.components.Surface
import io.element.android.libraries.designsystem.theme.components.Switch
import io.element.android.libraries.designsystem.theme.components.Text
import io.element.android.libraries.designsystem.theme.components.TopAppBar
import io.element.android.libraries.designsystem.theme.floatingDateBadgeBackground
import io.element.android.libraries.mediaviewer.api.local.LocalMediaRenderer
import io.element.android.libraries.preferences.api.store.VideoCompressionPreset
import io.element.android.libraries.textcomposer.TextComposer
import io.element.android.libraries.textcomposer.model.MessageComposerMode
import io.element.android.libraries.textcomposer.model.VoiceMessageState
import io.element.android.libraries.ui.strings.CommonStrings
import io.element.android.libraries.ui.utils.formatter.rememberFileSizeFormatter
import io.element.android.wysiwyg.display.TextDisplay
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import java.util.Locale
import kotlin.time.Duration.Companion.milliseconds

/**
 * Ref: https://www.figma.com/design/zftpgS6LjiczobJZ1GUNpt/Updates-to-Media---File-Upload?node-id=51-3514
 */
@Composable
fun AttachmentsPreviewView(
    state: AttachmentsPreviewState,
    localMediaRenderer: LocalMediaRenderer,
    modifier: Modifier = Modifier,
) {
    val canShowEditAction = when (state.sendActionState) {
        is SendActionState.Sending.Uploading -> false
        is SendActionState.Sending.Processing -> !state.sendActionState.displayProgress
        SendActionState.Done -> false
        SendActionState.Idle,
        is SendActionState.Sending.ReadyToUpload,
        is SendActionState.Failure -> true
    }

    fun postSendAttachment() {
        state.eventSink(AttachmentsPreviewEvent.SendAttachment)
    }

    fun postCancel() {
        state.eventSink(AttachmentsPreviewEvent.CancelAndDismiss)
    }

    fun postClearSendState() {
        state.eventSink(AttachmentsPreviewEvent.CancelAndClearSendState)
    }

    fun postOpenImageEditor() {
        state.eventSink(AttachmentsPreviewEvent.OpenImageEditor)
    }

    fun postCloseImageEditor() {
        state.eventSink(AttachmentsPreviewEvent.CloseImageEditor)
    }

    fun postResetImageEditor() {
        state.eventSink(AttachmentsPreviewEvent.ResetImageEdits)
    }

    fun postApplyImageEdits() {
        state.eventSink(AttachmentsPreviewEvent.ApplyImageEdits)
    }

    fun postOpenMarkup() {
        state.eventSink(AttachmentsPreviewEvent.OpenMarkup)
    }

    fun postCloseMarkup() {
        state.eventSink(AttachmentsPreviewEvent.CloseMarkup)
    }

    fun postApplyMarkup() {
        state.eventSink(AttachmentsPreviewEvent.ApplyMarkup)
    }

    BackHandler(enabled = state.sendActionState !is SendActionState.Sending.Uploading && state.sendActionState !is SendActionState.Done) {
        when (state.editorSession) {
            is EditorSession.Crop -> postCloseImageEditor()
            is EditorSession.Markup -> postCloseMarkup()
            null -> postCancel()
        }
    }

    val editorTransition = updateTransition(
        targetState = when (state.editorSession) {
            is EditorSession.Crop -> OpenEditor.Crop
            is EditorSession.Markup -> OpenEditor.Markup
            null -> null
        },
        label = "editor",
    )
    // True until an editor has finished fading out, so a tap mid-animation can't reach the preview.
    val isEditing = editorTransition.currentState != null || editorTransition.targetState != null
    // Where the image is heading, which flips the moment an editor starts closing. The shared
    // element needs the preview's half back as the animation *starts*, or the return has no
    // destination bounds to grow into.
    val isEditorOpening = editorTransition.targetState != null

    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    LaunchedEffect(isEditorOpening) {
        if (isEditorOpening) {
            focusManager.clearFocus()
            keyboardController?.hide()
        }
    }
    SharedTransitionLayout(modifier = modifier) {
        Box {
            Scaffold(
                // Inert while an editor covers it: drawing on top does not intercept pointer events,
                // so without this a swipe would still reach the pager underneath.
                modifier = if (isEditing) Modifier.inert() else Modifier,
                topBar = {
                    TopAppBar(
                        navigationIcon = {
                            BackButton(
                                onClick = ::postCancel,
                            )
                        },
                        title = {
                            Text(
                                modifier = Modifier.semantics {
                                    heading()
                                },
                                text = stringResource(R.string.screen_media_upload_preview_title),
                            )
                        },
                        actions = {
                            if (state.canEditImage && canShowEditAction) {
                                IconButton(
                                    onClick = ::postOpenImageEditor,
                                ) {
                                    Icon(
                                        imageVector = CompoundIcons.Crop(),
                                        contentDescription = stringResource(CommonStrings.action_edit),
                                    )
                                }
                                IconButton(
                                    onClick = ::postOpenMarkup,
                                ) {
                                    Icon(
                                        imageVector = CompoundIcons.Edit(),
                                        contentDescription = stringResource(R.string.screen_media_upload_preview_a11y_markup_open),
                                    )
                                }
                            }
                        }
                    )
                },
                // The content applies the navigation bar inset itself; without this the Scaffold adds
                // it a second time and the media sits higher here than in the editors.
                contentWindowInsets = WindowInsets(0),
            ) { paddingValues ->
                AttachmentPreviewContent(
                    modifier = Modifier.padding(paddingValues),
                    sharedTransitionScope = this@SharedTransitionLayout,
                    isEditorOpen = isEditorOpening,
                    state = state,
                    localMediaRenderer = localMediaRenderer,
                    onSendClick = ::postSendAttachment,
                )
            }
            // Kept through the exit animation, so the editor has something to draw while fading out.
            val lastImageEditorState = rememberLastNonNull(state.imageEditorState)
            val lastMarkupState = rememberLastNonNull(state.markupState)

            editorTransition.AnimatedVisibility(
                visible = { it == OpenEditor.Crop },
                enter = EnterTransition.None,
                exit = ExitTransition.None,
            ) {
                if (lastImageEditorState != null) {
                    AttachmentImageEditorView(
                        state = lastImageEditorState,
                        sharedTransitionScope = this@SharedTransitionLayout,
                        animatedVisibilityScope = this,
                        onCropRectChange = { cropRect ->
                            state.eventSink(AttachmentsPreviewEvent.UpdateImageCropRect(cropRect))
                        },
                        onRotateClick = { state.eventSink(AttachmentsPreviewEvent.RotateImageToTheLeft) },
                        onFlipHorizontallyClick = { state.eventSink(AttachmentsPreviewEvent.FlipImageHorizontally) },
                        onFlipVerticallyClick = { state.eventSink(AttachmentsPreviewEvent.FlipImageVertically) },
                        onCancelClick = ::postCloseImageEditor,
                        onResetClick = ::postResetImageEditor,
                        onDoneClick = ::postApplyImageEdits,
                    )
                }
            }
            editorTransition.AnimatedVisibility(
                visible = { it == OpenEditor.Markup },
                enter = EnterTransition.None,
                exit = ExitTransition.None,
            ) {
                if (lastMarkupState != null) {
                    AttachmentMarkupView(
                        state = lastMarkupState,
                        sharedTransitionScope = this@SharedTransitionLayout,
                        animatedVisibilityScope = this,
                        onCancelClick = ::postCloseMarkup,
                        onDoneClick = ::postApplyMarkup,
                        onColorPicked = { state.eventSink(AttachmentsPreviewEvent.SetMarkupColor(it)) },
                    )
                }
            }
        }
    }
    AttachmentSendStateView(
        sendActionState = state.sendActionState,
        isApplyingImageEdits = state.isApplyingImageEdits,
        displayImageEditError = state.displayImageEditError,
        onDismissImageEditError = { state.eventSink(AttachmentsPreviewEvent.ClearImageEditError) },
        onDismissClick = ::postClearSendState,
        onRetryClick = ::postSendAttachment
    )
}

@Composable
private fun AttachmentSendStateView(
    sendActionState: SendActionState,
    isApplyingImageEdits: Boolean,
    displayImageEditError: Boolean,
    onDismissImageEditError: () -> Unit,
    onDismissClick: () -> Unit,
    onRetryClick: () -> Unit
) {
    when {
        isApplyingImageEdits -> {
            ProgressDialog(
                type = ProgressDialogType.Indeterminate,
                text = stringResource(CommonStrings.common_preparing),
                showCancelButton = false,
                onDismissRequest = {},
            )
        }
        displayImageEditError -> {
            AlertDialog(
                title = stringResource(CommonStrings.common_error),
                content = stringResource(CommonStrings.common_something_went_wrong_message),
                onDismiss = onDismissImageEditError,
            )
        }
        else -> when (sendActionState) {
            is SendActionState.Sending.Processing -> {
                if (sendActionState.displayProgress) {
                    ProgressDialog(
                        type = ProgressDialogType.Indeterminate,
                        text = stringResource(CommonStrings.common_preparing),
                        showCancelButton = true,
                        onDismissRequest = onDismissClick,
                    )
                }
            }
            is SendActionState.Sending.Uploading -> {
                ProgressDialog(
                    type = ProgressDialogType.Indeterminate,
                    text = stringResource(id = CommonStrings.common_sending),
                    showCancelButton = true,
                    onDismissRequest = onDismissClick,
                )
            }
            is SendActionState.Failure -> {
                RetryDialog(
                    content = stringResource(sendAttachmentError(sendActionState.error)),
                    onDismiss = onDismissClick,
                    onRetry = onRetryClick
                )
            }
            SendActionState.Idle,
            is SendActionState.Sending.ReadyToUpload,
            SendActionState.Done -> Unit
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AttachmentPreviewContent(
    state: AttachmentsPreviewState,
    sharedTransitionScope: SharedTransitionScope,
    /** The image belongs to an editor, which is showing it instead. */
    isEditorOpen: Boolean,
    localMediaRenderer: LocalMediaRenderer,
    onSendClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .navigationBarsPadding(),
    ) {
        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.Center,
        ) {
            if (state.isGallery) {
                val pagerState = rememberPagerState(
                    initialPage = state.currentIndex,
                    pageCount = { state.attachments.size },
                )
                var isPillVisible by remember { mutableStateOf(true) }

                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize(),
                    beyondViewportPageCount = 1,
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    pageSpacing = 10.dp,
                ) { page ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .then(
                                if (page == pagerState.currentPage) {
                                    Modifier.sharedEditorImage(sharedTransitionScope, visible = !isEditorOpen)
                                } else {
                                    Modifier
                                }
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        val attachment = state.attachments[page]
                        when (attachment) {
                            is Attachment.Media -> {
                                // Keyed on the file: applying an edit swaps it, and a reused renderer
                                // would keep the pre-edit image on screen while the new one decodes.
                                key(attachment.localMedia.uri) {
                                    localMediaRenderer.Render(attachment.localMedia) {
                                        state.eventSink(AttachmentsPreviewEvent.MediaDisplayed(it.uri))
                                    }
                                }
                            }
                        }
                    }
                }

                LaunchedEffect(pagerState) {
                    snapshotFlow { pagerState.isScrollInProgress }
                        .collectLatest { isScrolling ->
                            if (isScrolling) {
                                isPillVisible = true
                            } else {
                                delay(2000.milliseconds)
                                isPillVisible = false
                            }
                        }
                }

                androidx.compose.animation.AnimatedVisibility(
                    visible = isPillVisible,
                    enter = fadeIn(animationSpec = tween(150)),
                    exit = fadeOut(animationSpec = tween(300)),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 8.dp),
                ) {
                    GalleryCarouselPill(
                        currentIndex = pagerState.currentPage + 1,
                        totalCount = state.totalCount,
                    )
                }

                LaunchedEffect(pagerState.currentPage) {
                    state.eventSink(AttachmentsPreviewEvent.SetCurrentCarouselIndex(pagerState.currentPage))
                }
            } else {
                val firstAttachment = state.attachments.first()
                when (firstAttachment) {
                    is Attachment.Media -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .sharedEditorImage(sharedTransitionScope, visible = !isEditorOpen),
                            contentAlignment = Alignment.Center,
                        ) {
                            key(firstAttachment.localMedia.uri) {
                                localMediaRenderer.Render(firstAttachment.localMedia) {
                                    state.eventSink(AttachmentsPreviewEvent.MediaDisplayed(it.uri))
                                }
                            }
                        }
                    }
                }
            }
        }
        val mediaInfo = (state.attachments[state.currentIndex] as? Attachment.Media)?.localMedia?.info
        if (mediaInfo?.isImageAttachment() == true) {
            ImageOptimizationSelector(state.mediaOptimizationSelectorState)
        } else if (mediaInfo?.mimeType?.isMimeTypeVideo() == true) {
            VideoPresetSelector(state = state.mediaOptimizationSelectorState)
        }

        val sizeFormatter = rememberFileSizeFormatter()
        if (state.displayFileTooLargeError) {
            val maxFileUploadSize = state.mediaOptimizationSelectorState.maxUploadSize.dataOrNull()
            if (maxFileUploadSize != null) {
                val content = stringResource(R.string.dialog_file_too_large_to_upload_subtitle, sizeFormatter.format(maxFileUploadSize, true))
                AlertDialog(
                    title = stringResource(R.string.dialog_file_too_large_to_upload_title),
                    content = content,
                    onDismiss = { state.eventSink(AttachmentsPreviewEvent.CancelAndDismiss) },
                )
            }
        }

        AttachmentsPreviewBottomActions(
            state = state,
            onSendClick = onSendClick,
            modifier = Modifier
                .fillMaxWidth()
                .background(ElementTheme.colors.bgCanvasDefault)
                .height(IntrinsicSize.Min)
                .imePadding(),
        )
    }
}

@Composable
private fun ImageOptimizationSelector(state: MediaOptimizationSelectorState) {
    if (state.displayMediaSelectorViews == true) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .niceClickable {
                    state.isImageOptimizationEnabled?.let { value ->
                        state.eventSink(MediaOptimizationSelectorEvent.SelectImageOptimization(!value))
                    }
                }
                .padding(horizontal = 16.dp, vertical = 16.dp)
        ) {
            Text(
                modifier = Modifier
                    .weight(1f)
                    .align(Alignment.CenterVertically),
                text = stringResource(R.string.screen_media_upload_preview_optimize_image_quality_title),
                style = ElementTheme.typography.fontBodyLgRegular,
            )
            Switch(
                modifier = Modifier.height(32.dp),
                checked = state.isImageOptimizationEnabled.orFalse(),
                onCheckedChange = { value -> state.eventSink(MediaOptimizationSelectorEvent.SelectImageOptimization(value)) },
            )
        }
    }
}

@Composable
private fun VideoPresetSelector(
    state: MediaOptimizationSelectorState,
) {
    val videoPresets = state.videoSizeEstimations.dataOrNull()
    var selectedPreset by remember(state.selectedVideoPreset) { mutableStateOf(state.selectedVideoPreset) }

    val displayDialog = state.displayVideoPresetSelectorDialog

    val sizeFormatter = rememberFileSizeFormatter()

    if (state.displayMediaSelectorViews == true && videoPresets != null && state.selectedVideoPreset != null) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 16.dp)
                .niceClickable { state.eventSink(MediaOptimizationSelectorEvent.OpenVideoPresetSelectorDialog) }
        ) {
            val estimation = videoPresets.find { it.preset == selectedPreset }
            val estimationMb = estimation?.sizeInBytes?.let { sizeFormatter.format(it, true) }
            val title = buildString {
                append(state.selectedVideoPreset.title())
                if (estimationMb != null) {
                    append(" ($estimationMb)")
                }
            }
            Text(text = title, style = ElementTheme.typography.fontBodyLgMedium)
            Text(
                text = stringResource(R.string.screen_media_upload_preview_change_video_quality_prompt),
                style = ElementTheme.typography.fontBodyLgMedium,
                color = ElementTheme.colors.textSecondary,
            )
        }
    }

    if (displayDialog) {
        VideoQualitySelectorDialog(
            selectedPreset = selectedPreset ?: VideoCompressionPreset.STANDARD,
            videoSizeEstimations = videoPresets ?: persistentListOf(),
            maxFileUploadSize = state.maxUploadSize.dataOrNull(),
            onSubmit = { preset ->
                selectedPreset = preset
                state.eventSink(MediaOptimizationSelectorEvent.SelectVideoPreset(preset))
            },
            onDismiss = { state.eventSink(MediaOptimizationSelectorEvent.DismissVideoPresetSelectorDialog) }
        )
    }
}

@Composable
private fun VideoQualitySelectorDialog(
    selectedPreset: VideoCompressionPreset,
    videoSizeEstimations: ImmutableList<VideoUploadEstimation>,
    maxFileUploadSize: Long?,
    onSubmit: (VideoCompressionPreset) -> Unit,
    onDismiss: () -> Unit,
) {
    val sizeFormatter = rememberFileSizeFormatter()

    var localSelectedPreset by remember(selectedPreset) { mutableStateOf(selectedPreset) }
    val subtitlePartNoFileSize = stringResource(R.string.dialog_video_quality_selector_subtitle_no_file_size)
    val subtitlePartWithFileSize = stringResource(R.string.dialog_video_quality_selector_subtitle_file_size)
    val subtitle = remember(maxFileUploadSize) {
        buildString {
            append(subtitlePartNoFileSize)
            if (maxFileUploadSize != null) {
                append(String.format(Locale.getDefault(), subtitlePartWithFileSize, sizeFormatter.format(maxFileUploadSize, true)))
            }
        }
    }
    ListDialog(
        title = stringResource(CommonStrings.dialog_video_quality_selector_title),
        subtitle = subtitle,
        onSubmit = { onSubmit(localSelectedPreset) },
        onDismissRequest = onDismiss,
        applyPaddingToContents = false,
    ) {
        for (videoEstimation in videoSizeEstimations) {
            val preset = videoEstimation.preset
            val isSelected = preset == localSelectedPreset
            item(
                key = preset,
                contentType = preset,
            ) {
                val estimationMb = sizeFormatter.format(videoEstimation.sizeInBytes, true)
                val title = "${preset.title()} ($estimationMb)"
                ListItem(
                    content = {
                        Text(
                            text = title,
                            style = ElementTheme.typography.fontBodyLgMedium,
                        )
                    },
                    supportingContent = {
                        Text(
                            text = preset.subtitle(),
                            style = ElementTheme.typography.fontBodyMdRegular,
                            color = ElementTheme.colors.textSecondary,
                        )
                    },
                    leadingContent = ListItemContent.RadioButton(
                        selected = isSelected,
                    ),
                    onClick = {
                        localSelectedPreset = preset
                    },
                    enabled = videoEstimation.canUpload,
                )
            }
        }
    }
}

@Composable
private fun AttachmentsPreviewBottomActions(
    state: AttachmentsPreviewState,
    onSendClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    TextComposer(
        modifier = modifier,
        state = state.textEditorState,
        voiceMessageState = VoiceMessageState.Idle,
        composerMode = MessageComposerMode.Attachment,
        onRequestFocus = {},
        onSendMessage = onSendClick,
        showTextFormatting = false,
        onResetComposerMode = {},
        onAddAttachment = {},
        onDismissTextFormatting = {},
        onVoiceRecorderEvent = {},
        onVoicePlayerEvent = {},
        onSendVoiceMessage = {},
        onDeleteVoiceMessage = {},
        onReceiveSuggestion = {},
        resolveMentionDisplay = { _, _ -> TextDisplay.Plain },
        resolveAtRoomMentionDisplay = { TextDisplay.Plain },
        onError = {},
        onTyping = {},
        onSelectRichContent = {},
    )
}

// Only preview in dark, dark theme is forced on the Node.
@Preview
@Composable
internal fun AttachmentsPreviewViewPreview(@PreviewParameter(AttachmentsPreviewStatePreviewParam::class) state: AttachmentsPreviewState) = ElementPreviewDark {
    AttachmentsPreviewView(
        state = state,
        localMediaRenderer = SampleMediaRenderer(),
    )
}

@Preview
@Composable
internal fun AttachmentsPreviewGalleryViewPreview() = ElementPreviewDark {
    AttachmentsPreviewView(
        state = anAttachmentsPreviewGalleryState(),
        localMediaRenderer = SampleMediaRenderer(),
    )
}

@PreviewsDayNight
@Composable
internal fun VideoQualitySelectorDialogPreview() {
    ElementPreview {
        VideoQualitySelectorDialog(
            selectedPreset = VideoCompressionPreset.STANDARD,
            videoSizeEstimations = persistentListOf(
                VideoUploadEstimation(VideoCompressionPreset.HIGH, 2_000_000, canUpload = false),
                VideoUploadEstimation(VideoCompressionPreset.STANDARD, 1_000_000, canUpload = true),
                VideoUploadEstimation(VideoCompressionPreset.LOW, 500_000, canUpload = true)
            ),
            maxFileUploadSize = 1_500_000,
            onSubmit = {},
            onDismiss = {},
        )
    }
}

@Composable
@ReadOnlyComposable
fun VideoCompressionPreset.title(): String {
    return stringResource(
        when (this) {
            VideoCompressionPreset.STANDARD -> CommonStrings.common_video_quality_standard
            VideoCompressionPreset.HIGH -> CommonStrings.common_video_quality_high
            VideoCompressionPreset.LOW -> CommonStrings.common_video_quality_low
        }
    )
}

@Composable
@ReadOnlyComposable
fun VideoCompressionPreset.subtitle(): String {
    return stringResource(
        when (this) {
            VideoCompressionPreset.STANDARD -> CommonStrings.common_video_quality_standard_description
            VideoCompressionPreset.HIGH -> CommonStrings.common_video_quality_high_description
            VideoCompressionPreset.LOW -> CommonStrings.common_video_quality_low_description
        }
    )
}

@Composable
internal fun GalleryCarouselPill(
    currentIndex: Int,
    totalCount: Int,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = ElementTheme.colors.floatingDateBadgeBackground,
        shadowElevation = 4.dp,
    ) {
        Text(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            text = stringResource(R.string.screen_media_upload_preview_item_count, currentIndex, totalCount),
            style = ElementTheme.typography.fontBodyMdMedium,
            color = ElementTheme.colors.textPrimary,
        )
    }
}

private enum class OpenEditor { Crop, Markup }

/** Hidden from screen readers and deaf to touches, for a screen something else is covering. */
private fun Modifier.inert(): Modifier = this
    .clearAndSetSemantics { }
    .pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                // Initial pass, so the children below never get the chance to react.
                awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
            }
        }
    }

/** Holds on to the last non-null value, so content can animate out after its state is gone. */
@Composable
private fun <T : Any> rememberLastNonNull(value: T?): T? {
    val holder = remember { mutableStateOf(value) }
    if (value != null) {
        holder.value = value
    }
    return holder.value
}

/**
 * The preview's half of the shared image. It is always composed — it stays behind the editors — so
 * its visibility is driven by the caller rather than by an [AnimatedVisibility].
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun Modifier.sharedEditorImage(
    sharedTransitionScope: SharedTransitionScope,
    visible: Boolean,
): Modifier = with(sharedTransitionScope) {
    this@sharedEditorImage.sharedElementWithCallerManagedVisibility(
        sharedContentState = rememberSharedContentState(key = SHARED_EDITOR_IMAGE_KEY),
        visible = visible,
    )
}
