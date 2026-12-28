/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.poll.impl.create

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import io.element.android.libraries.matrix.api.poll.PollKind
import kotlinx.collections.immutable.toImmutableList

class CreatePollStatePreviewParam : PreviewParameterProvider<CreatePollState> {
    override val values: Sequence<CreatePollState>
        get() = sequenceOf(
            aCreatePollState(
                mode = CreatePollState.Mode.New,
                canCreate = false,
                canAddAnswer = true,
                question = "",
                answers = listOf(
                    anAnswer("", false),
                    anAnswer("", false)
                ),
                pollKind = PollKind.Disclosed,
                showBackConfirmation = false,
                showDeleteConfirmation = false,
            ),
            aCreatePollState(
                mode = CreatePollState.Mode.New,
                canCreate = true,
                canAddAnswer = true,
                question = "What type of food should we have?",
                answers = listOf(
                    anAnswer("Italian \uD83C\uDDEE\uD83C\uDDF9", false),
                    anAnswer("Chinese \uD83C\uDDE8\uD83C\uDDF3", false),
                ),
                showBackConfirmation = false,
                showDeleteConfirmation = false,
                pollKind = PollKind.Undisclosed,
            ),
            aCreatePollState(
                mode = CreatePollState.Mode.New,
                canCreate = true,
                canAddAnswer = true,
                question = "What type of food should we have?",
                answers = listOf(
                    anAnswer("Italian \uD83C\uDDEE\uD83C\uDDF9", false),
                    anAnswer("Chinese \uD83C\uDDE8\uD83C\uDDF3", false),
                ),
                showBackConfirmation = true,
                showDeleteConfirmation = false,
                pollKind = PollKind.Undisclosed,
            ),
            aCreatePollState(
                mode = CreatePollState.Mode.New,
                canCreate = true,
                canAddAnswer = true,
                question = "What type of food should we have?",
                answers = listOf(
                    anAnswer("Italian \uD83C\uDDEE\uD83C\uDDF9", true),
                    anAnswer("Chinese \uD83C\uDDE8\uD83C\uDDF3", true),
                    anAnswer("Brazilian \uD83C\uDDE7\uD83C\uDDF7", true),
                    anAnswer("French \uD83C\uDDEB\uD83C\uDDF7", true),
                ),
                showBackConfirmation = false,
                showDeleteConfirmation = false,
                pollKind = PollKind.Undisclosed,
            ),
            aCreatePollState(
                mode = CreatePollState.Mode.New,
                canCreate = true,
                canAddAnswer = false,
                question = "Should there be more than 20 answers?",
                answers = listOf(
                    anAnswer("1", true),
                    anAnswer("2", true),
                    anAnswer("3", true),
                    anAnswer("4", true),
                    anAnswer("5", true),
                    anAnswer("6", true),
                    anAnswer("7", true),
                    anAnswer("8", true),
                    anAnswer("9", true),
                    anAnswer("10", true),
                    anAnswer("11", true),
                    anAnswer("12", true),
                    anAnswer("13", true),
                    anAnswer("14", true),
                    anAnswer("15", true),
                    anAnswer("16", true),
                    anAnswer("17", true),
                    anAnswer("18", true),
                    anAnswer("19", true),
                    anAnswer("20", true),
                ),
                showBackConfirmation = false,
                showDeleteConfirmation = false,
                pollKind = PollKind.Undisclosed,
            ),
            aCreatePollState(
                mode = CreatePollState.Mode.New,
                canCreate = true,
                canAddAnswer = true,
                question = "Lorem ipsum dolor sit amet, consectetur adipiscing elit, sed do eiusmod tempor incididunt ut labore et dolore magna aliqua." +
                    " Ut enim ad minim veniam, quis nostrud exercitation ullamco laboris nisi ut aliquip ex ea commodo consequat. Duis aute irure dolor" +
                    " in reprehenderit in voluptate velit esse cillum dolore eu fugiat nulla pariatur. Excepteur sint occaecat cupidatat non proident, sunt" +
                    " in culpa qui officia deserunt mollit anim id est laborum.",
                answers = listOf(
                    anAnswer(
                        "Lorem ipsum dolor sit amet, consectetur adipiscing elit, sed do eiusmod tempor incididunt ut labore et dolore magna aliqua." +
                            " Ut enim ad minim veniam, quis nostrud exercitation ullamco laboris nisi ut aliquip ex ea commodo consequat. Duis a.",
                        false
                    ),
                    anAnswer(
                        "Laboris nisi ut aliquip ex ea commodo consequat. Duis aute irure dolor in reprehenderit in voluptate velit esse cillum dolore" +
                            " eu fugiat nulla pariatur. Excepteur sint occaecat cupidatat non proident, sunt in culpa qui officia deserunt mol.",
                        false
                    ),
                ),
                showBackConfirmation = false,
                showDeleteConfirmation = false,
                pollKind = PollKind.Undisclosed,
            ),
            aCreatePollState(
                mode = CreatePollState.Mode.Edit,
                canCreate = false,
                canAddAnswer = true,
                question = "",
                answers = listOf(
                    anAnswer("", false),
                    anAnswer("", false)
                ),
                pollKind = PollKind.Disclosed,
                showDeleteConfirmation = false,
                showBackConfirmation = false,
            ),
            aCreatePollState(
                mode = CreatePollState.Mode.Edit,
                canCreate = false,
                canAddAnswer = true,
                question = "",
                answers = listOf(
                    anAnswer("", false),
                    anAnswer("", false)
                ),
                pollKind = PollKind.Disclosed,
                showDeleteConfirmation = true,
                showBackConfirmation = false,
            ),
            aCreatePollState(
                mode = CreatePollState.Mode.New,
                canCreate = true,
                canAddAnswer = true,
                question = "What type of food should we have?",
                answers = listOf(
                    anAnswer("Italian \uD83C\uDDEE\uD83C\uDDF9", false),
                    anAnswer("Chinese \uD83C\uDDE8\uD83C\uDDF3", false),
                    anAnswer("Brazilian \uD83C\uDDE7\uD83C\uDDF7", true),
                ),
                showBackConfirmation = false,
                showDeleteConfirmation = false,
                pollKind = PollKind.Disclosed,
                maxSelections = 2,
            ),
        )
}

private fun aCreatePollState(
    mode: CreatePollState.Mode,
    canCreate: Boolean,
    canAddAnswer: Boolean,
    question: String,
    answers: List<Answer>,
    showBackConfirmation: Boolean,
    showDeleteConfirmation: Boolean,
    pollKind: PollKind,
    maxSelections: Int = 1,
): CreatePollState {
    return CreatePollState(
        mode = mode,
        canSave = canCreate,
        canAddAnswer = canAddAnswer,
        question = TextFieldState(question),
        answers = answers.mapIndexed { index, answer -> answer.copy(id = index) }.toImmutableList(),
        showBackConfirmation = showBackConfirmation,
        showDeleteConfirmation = showDeleteConfirmation,
        pollKind = pollKind,
        maxSelections = maxSelections,
        maxAllowedSelections = answers.size,
        eventSink = {}
    )
}

private fun anAnswer(text: String, canDelete: Boolean) = Answer(
    id = 0,
    text = TextFieldState(text),
    canDelete = canDelete,
)
