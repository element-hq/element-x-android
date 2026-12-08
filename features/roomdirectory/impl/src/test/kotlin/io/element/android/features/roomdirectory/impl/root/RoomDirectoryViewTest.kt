/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2024, 2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

@file:OptIn(ExperimentalTestApi::class)

package io.element.android.features.roomdirectory.impl.root

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import com.google.common.truth.Truth.assertThat
import io.element.android.features.roomdirectory.api.RoomDescription
import io.element.android.libraries.testtags.TestTags
import io.element.android.libraries.ui.strings.CommonStrings
import io.element.android.tests.testutils.EnsureNeverCalled
import io.element.android.tests.testutils.EnsureNeverCalledWithParam
import io.element.android.tests.testutils.EventsRecorder
import io.element.android.tests.testutils.ensureCalledOnceWithParam
import io.element.android.tests.testutils.robolectric.RobolectricTest
import org.junit.Test

class RoomDirectoryViewTest : RobolectricTest() {
    @Test
    fun `typing text in search field updates the query`() = runAndroidComposeUiTest {
        val eventsRecorder = EventsRecorder<RoomDirectoryEvent>(expectEvents = false)
        val state = aRoomDirectoryState(
            eventSink = eventsRecorder,
        )
        setRoomDirectoryView(state = state)
        onNodeWithTag(TestTags.searchTextField.value).performTextInput(
            text = "Test"
        )
        assertThat(state.query.text.toString()).isEqualTo("Test")
    }

    @Test
    fun `clicking on clear in search field clears the query`() = runAndroidComposeUiTest {
        val eventsRecorder = EventsRecorder<RoomDirectoryEvent>(expectEvents = false)
        val state = aRoomDirectoryState(
            query = "Test",
            eventSink = eventsRecorder,
        )
        setRoomDirectoryView(state = state)
        onNodeWithContentDescription(activity!!.getString(CommonStrings.action_clear)).performClick()
        assertThat(state.query.text.toString()).isEmpty()
    }

    @Test
    fun `clicking on room item then onResultClick lambda is called once`() = runAndroidComposeUiTest {
        val eventsRecorder = EventsRecorder<RoomDirectoryEvent>()
        val state = aRoomDirectoryState(
            roomDescriptions = aRoomDescriptionList(),
            eventSink = eventsRecorder,
        )
        val clickedRoom = state.roomDescriptions.first()
        ensureCalledOnceWithParam(clickedRoom) { callback ->
            setRoomDirectoryView(
                state = state,
                onResultClick = callback,
            )
            onNodeWithText(clickedRoom.computedName).performClick()
        }
    }

    @Test
    fun `composing load more indicator emits expected Event`() = runAndroidComposeUiTest {
        val eventsRecorder = EventsRecorder<RoomDirectoryEvent>()
        val state = aRoomDirectoryState(
            displayLoadMoreIndicator = true,
            eventSink = eventsRecorder,
        )
        setRoomDirectoryView(state = state)
        eventsRecorder.assertSingle(RoomDirectoryEvent.LoadMore)
    }
}

private fun AndroidComposeUiTest<ComponentActivity>.setRoomDirectoryView(
    state: RoomDirectoryState,
    onBackClick: () -> Unit = EnsureNeverCalled(),
    onResultClick: (RoomDescription) -> Unit = EnsureNeverCalledWithParam(),
) {
    setContent {
        RoomDirectoryView(
            state = state,
            onResultClick = onResultClick,
            onBackClick = onBackClick,
        )
    }
}
