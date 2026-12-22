/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

@file:OptIn(ExperimentalTestApi::class)

package io.element.android.features.poll.impl.create

import androidx.activity.ComponentActivity
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import com.google.common.truth.Truth.assertThat
import io.element.android.features.poll.impl.PollConstants
import io.element.android.features.poll.impl.R
import io.element.android.libraries.matrix.api.poll.PollKind
import io.element.android.tests.testutils.EventsRecorder
import io.element.android.tests.testutils.robolectric.RobolectricTest
import kotlinx.collections.immutable.persistentListOf
import org.junit.Test

class CreatePollViewTest : RobolectricTest() {
    @Test
    fun `typing a question updates the question`() = runAndroidComposeUiTest {
        val state = aCreatePollState()
        setCreatePollView(state)
        onAllNodes(hasSetTextAction())[0].performTextInput("A question?")
        assertThat(state.question.text.toString()).isEqualTo("A question?")
    }

    @Test
    fun `typing an answer updates the answer`() = runAndroidComposeUiTest {
        val state = aCreatePollState()
        setCreatePollView(state)
        onAllNodes(hasSetTextAction())[2].performTextInput("Answer 2")
        assertThat(state.answers[0].text.text.toString()).isEmpty()
        assertThat(state.answers[1].text.text.toString()).isEqualTo("Answer 2")
    }

    @Test
    fun `an answer with more than the max length is truncated`() = runAndroidComposeUiTest {
        val state = aCreatePollState()
        setCreatePollView(state)
        onAllNodes(hasSetTextAction())[1].performTextInput("A".repeat(PollConstants.MAX_ANSWER_LENGTH + 1))
        assertThat(state.answers[0].text.text.toString()).isEqualTo("A".repeat(PollConstants.MAX_ANSWER_LENGTH))
    }

    @Test
    fun `answer fields keep their label once filled`() = runAndroidComposeUiTest {
        setCreatePollView(aCreatePollState())
        val resources = activity!!.resources
        val firstLabel = resources.getString(R.string.screen_create_poll_answer_hint, 1)
        val secondLabel = resources.getString(R.string.screen_create_poll_answer_hint, 2)
        val textFields = onAllNodes(hasSetTextAction())
        textFields[1].performTextInput("Answer 1")
        textFields[2].performTextInput("Answer 2")
        textFields[1].assert(hasText(firstLabel))
        textFields[2].assert(hasText(secondLabel))
    }
}

private fun aCreatePollState() = CreatePollState(
    mode = CreatePollState.Mode.New,
    canSave = false,
    canAddAnswer = true,
    question = TextFieldState(),
    answers = persistentListOf(
        Answer(id = 0, text = TextFieldState(), canDelete = false),
        Answer(id = 1, text = TextFieldState(), canDelete = false),
    ),
    pollKind = PollKind.Disclosed,
    maxSelections = 1,
    maxAllowedSelections = 2,
    showBackConfirmation = false,
    showDeleteConfirmation = false,
    eventSink = EventsRecorder(expectEvents = false),
)

private fun AndroidComposeUiTest<ComponentActivity>.setCreatePollView(
    state: CreatePollState,
) {
    setContent {
        CreatePollView(state = state)
    }
}
