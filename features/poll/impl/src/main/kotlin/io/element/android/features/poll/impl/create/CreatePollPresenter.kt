/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.poll.impl.create

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import im.vector.app.features.analytics.plan.Composer
import im.vector.app.features.analytics.plan.PollCreation
import io.element.android.features.messages.api.MessageComposerContext
import io.element.android.features.poll.api.create.CreatePollMode
import io.element.android.features.poll.impl.data.PollRepository
import io.element.android.libraries.architecture.Presenter
import io.element.android.libraries.matrix.api.poll.PollAnswer
import io.element.android.libraries.matrix.api.poll.PollKind
import io.element.android.libraries.matrix.api.poll.isDisclosed
import io.element.android.libraries.matrix.api.timeline.Timeline
import io.element.android.services.analytics.api.AnalyticsService
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.launch
import timber.log.Timber

@AssistedInject
class CreatePollPresenter(
    repositoryFactory: PollRepository.Factory,
    private val analyticsService: AnalyticsService,
    private val messageComposerContext: MessageComposerContext,
    @Assisted private val navigateUp: () -> Unit,
    @Assisted private val mode: CreatePollMode,
    @Assisted private val timelineMode: Timeline.Mode,
) : Presenter<CreatePollState> {
    @AssistedFactory
    fun interface Factory {
        fun create(
            timelineMode: Timeline.Mode,
            navigateUp: () -> Unit,
            mode: CreatePollMode
        ): CreatePollPresenter
    }

    private val repository = repositoryFactory.create(timelineMode)

    @Composable
    override fun present(): CreatePollState {
        // The initial state of the form. In edit mode this will be populated with the poll being edited.
        var initialPoll: PollFormState by rememberSaveable(stateSaver = pollFormStateSaver) {
            mutableStateOf(PollFormState.Empty)
        }
        // The current state of the form.
        val questionState = rememberTextFieldState(initialPoll.question)
        var answerFields: ImmutableList<AnswerField> by rememberSaveable(stateSaver = answerFieldsSaver) {
            mutableStateOf(initialPoll.answers.toAnswerFields())
        }
        var isDisclosed: Boolean by rememberSaveable { mutableStateOf(initialPoll.isDisclosed) }
        var maxSelections: Int by rememberSaveable { mutableIntStateOf(initialPoll.maxSelections) }
        val poll: PollFormState by remember {
            derivedStateOf {
                PollFormState(
                    question = questionState.text.toString(),
                    answers = answerFields.map { it.textFieldState.text.toString() }.toImmutableList(),
                    isDisclosed = isDisclosed,
                    maxSelections = maxSelections,
                )
            }
        }

        // Whether the form has been changed from the initial state
        val isDirty: Boolean by remember { derivedStateOf { poll != initialPoll } }

        var showBackConfirmation: Boolean by rememberSaveable { mutableStateOf(false) }
        var showDeleteConfirmation: Boolean by rememberSaveable { mutableStateOf(false) }

        LaunchedEffect(Unit) {
            if (mode is CreatePollMode.EditPoll) {
                repository.getPoll(mode.eventId).onSuccess {
                    val loadedPoll = PollFormState(
                        question = it.question,
                        answers = it.answers.map(PollAnswer::text).toImmutableList(),
                        isDisclosed = it.kind.isDisclosed,
                        maxSelections = it.maxSelections.toInt(),
                    )
                    initialPoll = loadedPoll
                    questionState.setTextAndPlaceCursorAtEnd(loadedPoll.question)
                    answerFields = loadedPoll.answers.toAnswerFields()
                    isDisclosed = loadedPoll.isDisclosed
                    maxSelections = loadedPoll.maxSelections
                }.onFailure {
                    analyticsService.trackGetPollFailed(it)
                    navigateUp()
                }
            }
        }

        val canSave: Boolean by remember { derivedStateOf { poll.isValid } }
        val canAddAnswer: Boolean by remember { derivedStateOf { poll.canAddAnswer } }
        val immutableAnswers: ImmutableList<Answer> by remember {
            derivedStateOf {
                val canDeleteAnswer = poll.canDeleteAnswer
                answerFields.map { answerField ->
                    Answer(
                        id = answerField.id,
                        text = answerField.textFieldState,
                        canDelete = canDeleteAnswer,
                    )
                }.toImmutableList()
            }
        }

        val scope = rememberCoroutineScope()

        fun handleEvent(event: CreatePollEvent) {
            when (event) {
                is CreatePollEvent.Save -> scope.launch {
                    if (canSave) {
                        repository.savePoll(
                            existingPollId = when (mode) {
                                is CreatePollMode.EditPoll -> mode.eventId
                                is CreatePollMode.NewPoll -> null
                            },
                            question = poll.question,
                            answers = poll.answers,
                            pollKind = poll.pollKind,
                            maxSelections = poll.maxSelections,
                        ).onSuccess {
                            analyticsService.capturePollSaved(
                                isUndisclosed = poll.pollKind == PollKind.Undisclosed,
                                numberOfAnswers = poll.answers.size,
                            )
                        }.onFailure {
                            analyticsService.trackSavePollFailed(it, mode)
                        }
                        navigateUp()
                    } else {
                        Timber.d("Cannot create poll")
                    }
                }
                is CreatePollEvent.Delete -> {
                    if (mode !is CreatePollMode.EditPoll) {
                        return
                    }

                    if (!event.confirmed) {
                        showDeleteConfirmation = true
                        return
                    }

                    scope.launch {
                        showDeleteConfirmation = false
                        repository.deletePoll(mode.eventId)
                        navigateUp()
                    }
                }
                is CreatePollEvent.AddAnswer -> {
                    if (poll.canAddAnswer) {
                        val newId = (answerFields.maxOfOrNull { it.id } ?: -1) + 1
                        answerFields = (answerFields + AnswerField(newId, TextFieldState())).toImmutableList()
                    }
                }
                is CreatePollEvent.RemoveAnswer -> {
                    val currentPoll = poll
                    val newPoll = currentPoll.withAnswerRemoved(event.index)
                    if (newPoll.answers.size != currentPoll.answers.size) {
                        answerFields = answerFields.filterIndexed { i, _ -> i != event.index }.toImmutableList()
                        maxSelections = newPoll.maxSelections
                    }
                }
                is CreatePollEvent.SetPollKind -> {
                    isDisclosed = event.pollKind.isDisclosed
                }
                is CreatePollEvent.SetMaxSelections -> {
                    maxSelections = event.maxSelections
                }
                is CreatePollEvent.NavBack -> {
                    navigateUp()
                }
                CreatePollEvent.ConfirmNavBack -> {
                    val shouldConfirm = isDirty
                    if (shouldConfirm) {
                        showBackConfirmation = true
                    } else {
                        navigateUp()
                    }
                }
                is CreatePollEvent.HideConfirmation -> {
                    showBackConfirmation = false
                    showDeleteConfirmation = false
                }
            }
        }

        return CreatePollState(
            mode = when (mode) {
                is CreatePollMode.NewPoll -> CreatePollState.Mode.New
                is CreatePollMode.EditPoll -> CreatePollState.Mode.Edit
            },
            canSave = canSave,
            canAddAnswer = canAddAnswer,
            question = questionState,
            answers = immutableAnswers,
            pollKind = poll.pollKind,
            maxSelections = poll.maxSelections,
            maxAllowedSelections = poll.answers.size,
            showBackConfirmation = showBackConfirmation,
            showDeleteConfirmation = showDeleteConfirmation,
            eventSink = ::handleEvent,
        )
    }

    private fun AnalyticsService.capturePollSaved(
        isUndisclosed: Boolean,
        numberOfAnswers: Int,
    ) {
        capture(
            Composer(
                inThread = messageComposerContext.composerMode.inThread,
                isEditing = mode is CreatePollMode.EditPoll,
                isReply = messageComposerContext.composerMode.isReply,
                messageType = Composer.MessageType.Poll,
            )
        )
        capture(
            PollCreation(
                action = when (mode) {
                    is CreatePollMode.EditPoll -> PollCreation.Action.Edit
                    is CreatePollMode.NewPoll -> PollCreation.Action.Create
                },
                isUndisclosed = isUndisclosed,
                numberOfAnswers = numberOfAnswers,
            )
        )
    }
}

private fun AnalyticsService.trackGetPollFailed(cause: Throwable) {
    val exception = CreatePollException.GetPollFailed(
        message = "Tried to edit poll but couldn't get poll",
        cause = cause,
    )
    Timber.e(exception)
    trackError(exception)
}

private fun AnalyticsService.trackSavePollFailed(cause: Throwable, mode: CreatePollMode) {
    val exception = CreatePollException.SavePollFailed(
        message = when (mode) {
            CreatePollMode.NewPoll -> "Failed to create poll"
            is CreatePollMode.EditPoll -> "Failed to edit poll"
        },
        cause = cause,
    )
    Timber.e(exception)
    trackError(exception)
}

/**
 * Holds the [TextFieldState] of an answer, with a stable [id] to identify it in the list.
 */
internal data class AnswerField(
    val id: Int,
    val textFieldState: TextFieldState,
)

private fun List<String>.toAnswerFields(): ImmutableList<AnswerField> {
    return mapIndexed { index, text -> AnswerField(id = index, textFieldState = TextFieldState(text)) }.toImmutableList()
}

private val answerFieldsSaver: Saver<ImmutableList<AnswerField>, Any> = listSaver(
    save = { answerFields -> answerFields.map { it.textFieldState.text.toString() } },
    restore = { texts -> texts.toAnswerFields() },
)
