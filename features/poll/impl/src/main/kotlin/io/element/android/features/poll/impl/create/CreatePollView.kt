/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.poll.impl.create

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.maxLengthTrim
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.unit.dp
import io.element.android.compound.theme.ElementTheme
import io.element.android.compound.tokens.generated.CompoundIcons
import io.element.android.features.poll.impl.PollConstants
import io.element.android.features.poll.impl.R
import io.element.android.libraries.designsystem.components.button.BackButton
import io.element.android.libraries.designsystem.components.dialogs.ConfirmationDialog
import io.element.android.libraries.designsystem.components.dialogs.SaveChangesDialog
import io.element.android.libraries.designsystem.components.list.ListItemContent
import io.element.android.libraries.designsystem.preview.ElementPreview
import io.element.android.libraries.designsystem.preview.PreviewsDayNight
import io.element.android.libraries.designsystem.theme.components.HorizontalDivider
import io.element.android.libraries.designsystem.theme.components.Icon
import io.element.android.libraries.designsystem.theme.components.IconSource
import io.element.android.libraries.designsystem.theme.components.ListItem
import io.element.android.libraries.designsystem.theme.components.ListItemStyle
import io.element.android.libraries.designsystem.theme.components.Scaffold
import io.element.android.libraries.designsystem.theme.components.Text
import io.element.android.libraries.designsystem.theme.components.TextButton
import io.element.android.libraries.designsystem.theme.components.TextField
import io.element.android.libraries.designsystem.theme.components.TopAppBar
import io.element.android.libraries.matrix.api.poll.PollKind
import io.element.android.libraries.ui.strings.CommonStrings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@Composable
fun CreatePollView(
    state: CreatePollState,
    modifier: Modifier = Modifier,
) {
    val coroutineScope = rememberCoroutineScope()

    val navBack = { state.eventSink(CreatePollEvent.ConfirmNavBack) }
    BackHandler(onBack = navBack)
    if (state.showBackConfirmation) {
        SaveChangesDialog(
            onSaveClick = { state.eventSink(CreatePollEvent.Save) },
            onDiscardClick = { state.eventSink(CreatePollEvent.NavBack) },
            onDismiss = { state.eventSink(CreatePollEvent.HideConfirmation) },
        )
    }
    if (state.showDeleteConfirmation) {
        ConfirmationDialog(
            title = stringResource(id = R.string.screen_edit_poll_delete_confirmation_title),
            content = stringResource(id = R.string.screen_edit_poll_delete_confirmation),
            onSubmitClick = { state.eventSink(CreatePollEvent.Delete(confirmed = true)) },
            onDismiss = { state.eventSink(CreatePollEvent.HideConfirmation) }
        )
    }
    val questionFocusRequester = remember { FocusRequester() }
    val answerFocusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        questionFocusRequester.requestFocus()
    }
    Scaffold(
        modifier = modifier,
        topBar = {
            CreatePollTopAppBar(
                mode = state.mode,
                saveEnabled = state.canSave,
                onBackClick = navBack,
                onSaveClick = { state.eventSink(CreatePollEvent.Save) }
            )
        },
    ) { paddingValues ->
        val lazyListState = rememberLazyListState()
        LazyColumn(
            modifier = Modifier
                .padding(paddingValues)
                .consumeWindowInsets(paddingValues)
                .imePadding()
                .fillMaxSize(),
            state = lazyListState,
        ) {
            item {
                Column {
                    ListItem(
                        content = {
                            TextField(
                                label = stringResource(id = R.string.screen_create_poll_question_desc),
                                state = state.question,
                                modifier = Modifier
                                    .focusRequester(questionFocusRequester)
                                    .fillMaxWidth(),
                                placeholder = stringResource(id = R.string.screen_create_poll_question_hint),
                                keyboardOptions = keyboardOptions,
                            )
                        }
                    )
                }
            }
            itemsIndexed(
                items = state.answers,
                key = { _, answer -> answer.id },
            ) { index, answer ->
                val isLastItem = index == state.answers.size - 1
                val style = if (answer.canDelete) ListItemStyle.Destructive else ListItemStyle.Default
                ListItem(
                    content = {
                        // Not using trailingContent, it would be aligned with the label instead of the field.
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.Bottom,
                        ) {
                            TextField(
                                label = stringResource(id = R.string.screen_create_poll_answer_hint, index + 1),
                                state = answer.text,
                                inputTransformation = InputTransformation.maxLengthTrim(PollConstants.MAX_ANSWER_LENGTH),
                                modifier = Modifier
                                    .then(if (isLastItem) Modifier.focusRequester(answerFocusRequester) else Modifier)
                                    .weight(1f),
                                keyboardOptions = keyboardOptions,
                            )
                            Icon(
                                imageVector = CompoundIcons.Delete(),
                                contentDescription = stringResource(R.string.screen_create_poll_delete_option_a11y, answer.text.text.toString()),
                                modifier = Modifier
                                    .padding(bottom = 16.dp)
                                    .clickable(answer.canDelete) {
                                        state.eventSink(CreatePollEvent.RemoveAnswer(index))
                                    },
                                tint = style.trailingIconColor(),
                            )
                        }
                    },
                    style = style,
                )
            }
            if (state.canAddAnswer) {
                item {
                    ListItem(
                        content = { Text(text = stringResource(id = R.string.screen_create_poll_add_option_btn)) },
                        leadingContent = ListItemContent.Icon(
                            iconSource = IconSource.Vector(CompoundIcons.Plus()),
                        ),
                        style = ListItemStyle.Primary,
                        onClick = {
                            state.eventSink(CreatePollEvent.AddAnswer)
                            coroutineScope.launch(Dispatchers.Main) {
                                lazyListState.animateScrollToItem(state.answers.size + 1)
                                answerFocusRequester.requestFocus()
                            }
                        },
                    )
                }
            }
            item {
                Column {
                    HorizontalDivider()
                    ListItem(
                        content = { Text(text = stringResource(id = R.string.screen_create_poll_votes_allowed_per_person)) },
                        trailingContent = ListItemContent.Custom {
                            MaxSelectionsStepper(
                                current = state.maxSelections,
                                max = state.maxAllowedSelections,
                                onDecrement = { state.eventSink(CreatePollEvent.SetMaxSelections(state.maxSelections - 1)) },
                                onIncrement = { state.eventSink(CreatePollEvent.SetMaxSelections(state.maxSelections + 1)) },
                            )
                        },
                    )
                    ListItem(
                        content = { Text(text = stringResource(id = R.string.screen_create_poll_anonymous_headline)) },
                        supportingContent = { Text(text = stringResource(id = R.string.screen_create_poll_anonymous_desc)) },
                        trailingContent = ListItemContent.Switch(
                            checked = state.pollKind == PollKind.Undisclosed,
                        ),
                        onClick = {
                            state.eventSink(
                                CreatePollEvent.SetPollKind(
                                    if (state.pollKind == PollKind.Disclosed) PollKind.Undisclosed else PollKind.Disclosed
                                )
                            )
                        },
                    )
                    if (state.canDelete) {
                        ListItem(
                            content = { Text(text = stringResource(id = CommonStrings.action_delete_poll)) },
                            style = ListItemStyle.Destructive,
                            onClick = { state.eventSink(CreatePollEvent.Delete(confirmed = false)) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CreatePollTopAppBar(
    mode: CreatePollState.Mode,
    saveEnabled: Boolean,
    onBackClick: () -> Unit = {},
    onSaveClick: () -> Unit = {},
) {
    TopAppBar(
        titleStr = when (mode) {
            CreatePollState.Mode.New -> stringResource(id = R.string.screen_create_poll_title)
            CreatePollState.Mode.Edit -> stringResource(id = R.string.screen_edit_poll_title)
        },
        navigationIcon = {
            BackButton(onClick = onBackClick)
        },
        actions = {
            TextButton(
                text = when (mode) {
                    CreatePollState.Mode.New -> stringResource(id = CommonStrings.action_create)
                    CreatePollState.Mode.Edit -> stringResource(id = CommonStrings.action_done)
                },
                onClick = onSaveClick,
                enabled = saveEnabled,
            )
        }
    )
}

@Composable
private fun MaxSelectionsStepper(
    current: Int,
    max: Int,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = CompoundIcons.Minus(),
            contentDescription = stringResource(id = CommonStrings.a11y_create_poll_votes_allowed_decrease),
            modifier = Modifier
                .clickable(enabled = current > 1) { onDecrement() }
                .size(32.dp)
                .padding(4.dp),
            tint = if (current > 1) {
                ElementTheme.colors.bgAccentRest
            } else {
                ElementTheme.colors.iconDisabled
            },
        )
        Text(
            text = current.toString(),
            modifier = Modifier.padding(horizontal = 12.dp),
            style = ElementTheme.typography.fontBodyLgRegular,
        )
        Icon(
            imageVector = CompoundIcons.Plus(),
            contentDescription = stringResource(id = CommonStrings.a11y_create_poll_votes_allowed_increase),
            modifier = Modifier
                .clickable(enabled = current < max) { onIncrement() }
                .size(32.dp)
                .padding(4.dp),
            tint = if (current < max) {
                ElementTheme.colors.bgAccentRest
            } else {
                ElementTheme.colors.iconDisabled
            },
        )
    }
}

@PreviewsDayNight
@Composable
internal fun CreatePollViewPreview(
    @PreviewParameter(CreatePollStatePreviewParam::class) state: CreatePollState
) = ElementPreview {
    CreatePollView(
        state = state,
    )
}

private val keyboardOptions = KeyboardOptions.Default.copy(
    capitalization = KeyboardCapitalization.Sentences,
    imeAction = ImeAction.Next,
)
