/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.login.impl.loginlinkerror

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import io.element.android.appconfig.AuthenticationConfig
import io.element.android.features.login.api.LoginLinkError
import io.element.android.features.login.impl.R
import io.element.android.libraries.ui.strings.CommonStrings
import io.element.android.tests.testutils.EnsureNeverCalled
import io.element.android.tests.testutils.EnsureNeverCalledWithParam
import io.element.android.tests.testutils.clickOn
import io.element.android.tests.testutils.ensureCalledOnce
import io.element.android.tests.testutils.ensureCalledOnceWithParam
import io.element.android.tests.testutils.pressBackKey
import io.element.android.tests.testutils.robolectric.RobolectricTest
import org.junit.Test

private val AN_ELEMENT_PRO_REQUIRED_ERROR = LoginLinkError.ElementProRequired(
    accountProviderTitle = "example.org",
    applicationId = "io.element.enterprise",
)

class LoginLinkErrorViewTest : RobolectricTest() {
    @Test
    fun `clicking on Ok invokes the expected callback`() = runAndroidComposeUiTest {
        ensureCalledOnce { callback ->
            setLoginLinkErrorView(onDone = callback)
            clickOn(CommonStrings.action_ok)
        }
    }

    @Test
    fun `pressing back invokes the expected callback`() = runAndroidComposeUiTest {
        ensureCalledOnce { callback ->
            setLoginLinkErrorView(onDone = callback)
            pressBackKey()
        }
    }

    @Test
    fun `when multi account is enabled, the maximum number of accounts is displayed`() = runAndroidComposeUiTest {
        setLoginLinkErrorView(error = LoginLinkError.AccountLimitReached(isMultiAccountEnabled = true))
        val activity = requireNotNull(activity)
        val max = AuthenticationConfig.MAX_NUMBER_OF_ACCOUNTS
        onNodeWithText(activity.resources.getQuantityString(R.plurals.screen_multi_account_limit_title, max, max)).assertExists()
        onNodeWithText(activity.getString(R.string.screen_multi_account_limit_subtitle)).assertExists()
    }

    @Test
    fun `when multi account is disabled, a single account is displayed`() = runAndroidComposeUiTest {
        setLoginLinkErrorView(error = LoginLinkError.AccountLimitReached(isMultiAccountEnabled = false))
        val activity = requireNotNull(activity)
        onNodeWithText(activity.resources.getQuantityString(R.plurals.screen_multi_account_limit_title, 1, 1)).assertExists()
        onNodeWithText(activity.getString(R.string.screen_multi_account_limit_subtitle_disabled)).assertExists()
    }

    @Test
    fun `when the account provider is not allowed, the account providers are displayed`() = runAndroidComposeUiTest {
        setLoginLinkErrorView(
            error = LoginLinkError.UnauthorizedAccountProvider(
                accountProviderTitle = "example.org",
                allowedAccountProviderTitles = listOf("element.io", "matrix.org"),
            )
        )
        val activity = requireNotNull(activity)
        onNodeWithText(activity.getString(R.string.screen_change_server_error_unauthorized_homeserver_title, "example.org")).assertExists()
        onNodeWithText(activity.getString(R.string.screen_change_server_error_unauthorized_homeserver_content, "element.io, matrix.org")).assertExists()
    }

    @Test
    fun `when Element Pro is required, the account provider is displayed`() = runAndroidComposeUiTest {
        setLoginLinkErrorView(error = AN_ELEMENT_PRO_REQUIRED_ERROR)
        val activity = requireNotNull(activity)
        onNodeWithText(activity.getString(R.string.screen_change_server_error_element_pro_required_title)).assertExists()
        onNodeWithText(activity.getString(R.string.screen_change_server_error_element_pro_required_message, "example.org")).assertExists()
    }

    @Test
    fun `when Element Pro is required, clicking on Google Play invokes the expected callback`() = runAndroidComposeUiTest {
        ensureCalledOnceWithParam("io.element.enterprise") { callback ->
            setLoginLinkErrorView(
                error = AN_ELEMENT_PRO_REQUIRED_ERROR,
                onOpenGooglePlay = callback,
            )
            clickOn(R.string.screen_change_server_error_element_pro_required_action_android)
        }
    }

    @Test
    fun `when Element Pro is required, clicking on Cancel invokes the expected callback`() = runAndroidComposeUiTest {
        ensureCalledOnce { callback ->
            setLoginLinkErrorView(
                error = AN_ELEMENT_PRO_REQUIRED_ERROR,
                onDone = callback,
            )
            clickOn(CommonStrings.action_cancel)
        }
    }
}

private fun AndroidComposeUiTest<ComponentActivity>.setLoginLinkErrorView(
    error: LoginLinkError = LoginLinkError.AccountLimitReached(isMultiAccountEnabled = true),
    onOpenGooglePlay: (String) -> Unit = EnsureNeverCalledWithParam(),
    onDone: () -> Unit = EnsureNeverCalled(),
) {
    setContent {
        LoginLinkErrorView(
            error = error,
            onOpenGooglePlay = onOpenGooglePlay,
            onDone = onDone,
        )
    }
}
