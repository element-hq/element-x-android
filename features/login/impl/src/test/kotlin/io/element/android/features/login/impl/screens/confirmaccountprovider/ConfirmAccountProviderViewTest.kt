/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

@file:OptIn(ExperimentalTestApi::class)

package io.element.android.features.login.impl.screens.confirmaccountprovider

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import com.google.common.truth.Truth.assertThat
import io.element.android.libraries.matrix.api.auth.OAuthDetails
import io.element.android.libraries.testtags.TestTags
import io.element.android.tests.testutils.EnsureNeverCalled
import io.element.android.tests.testutils.EnsureNeverCalledWithParam
import io.element.android.tests.testutils.EventsRecorder
import io.element.android.tests.testutils.ensureCalledOnce
import io.element.android.tests.testutils.pressBack
import io.element.android.tests.testutils.robolectric.RobolectricTest
import org.junit.Test

class ConfirmAccountProviderViewTest : RobolectricTest() {
    @Test
    fun `clicking on back invokes the expected callback`() = runAndroidComposeUiTest {
        val eventSink = EventsRecorder<ConfirmAccountProviderEvent>(expectEvents = false)
        ensureCalledOnce {
            setConfirmAccountProviderView(
                state = aConfirmAccountProviderState(
                    eventSink = eventSink,
                ),
                onBackClick = it,
            )
            pressBack()
        }
    }

    @Test
    fun `typing updates the account provider input`() = runAndroidComposeUiTest {
        val eventSink = EventsRecorder<ConfirmAccountProviderEvent>(expectEvents = false)
        val state = aConfirmAccountProviderState(accountProviderInput = "", eventSink = eventSink)
        setConfirmAccountProviderView(state = state)
        onNodeWithTag(TestTags.changeServerServer.value).performTextInput("element.io")
        assertThat(state.accountProviderInput.text.toString()).isEqualTo("element.io")
    }

    @Test
    fun `ime action with a suggestion accepts it without submitting`() = runAndroidComposeUiTest {
        val eventSink = EventsRecorder<ConfirmAccountProviderEvent>(expectEvents = false)
        val state = aConfirmAccountProviderState(
            accountProviderInput = "element",
            accountProviderSuggestion = "element.io",
            eventSink = eventSink,
        )
        setConfirmAccountProviderView(state = state)
        onNodeWithTag(TestTags.changeServerServer.value).performImeAction()
        assertThat(state.accountProviderInput.text.toString()).isEqualTo("element.io")
    }

    @Test
    fun `ime action without a suggestion submits the input`() = runAndroidComposeUiTest {
        val eventSink = EventsRecorder<ConfirmAccountProviderEvent>()
        setConfirmAccountProviderView(state = aConfirmAccountProviderState(accountProviderInput = "matrix.org", eventSink = eventSink))
        onNodeWithTag(TestTags.changeServerServer.value).performImeAction()
        eventSink.assertSingle(ConfirmAccountProviderEvent.Continue("matrix.org"))
    }

    @Test
    fun `clicking on continue submits the input with the accepted suggestion`() = runAndroidComposeUiTest {
        val eventSink = EventsRecorder<ConfirmAccountProviderEvent>()
        setConfirmAccountProviderView(
            state = aConfirmAccountProviderState(
                accountProviderInput = "element",
                accountProviderSuggestion = "element.io",
                eventSink = eventSink,
            )
        )
        onNodeWithTag(TestTags.loginContinue.value).performClick()
        eventSink.assertSingle(ConfirmAccountProviderEvent.Continue("element.io"))
    }

    private fun AndroidComposeUiTest<ComponentActivity>.setConfirmAccountProviderView(
        state: ConfirmAccountProviderState,
        onBackClick: () -> Unit = EnsureNeverCalled(),
        onOAuthDetails: (OAuthDetails) -> Unit = EnsureNeverCalledWithParam(),
        onNeedLoginPassword: () -> Unit = EnsureNeverCalled(),
        onLearnMoreClick: () -> Unit = EnsureNeverCalled(),
    ) {
        setContent {
            ConfirmAccountProviderView(
                state = state,
                onBackClick = onBackClick,
                onOAuthDetails = onOAuthDetails,
                onNeedLoginPassword = onNeedLoginPassword,
                onLearnMoreClick = onLearnMoreClick,
            )
        }
    }
}
