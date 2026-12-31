/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.login.impl.loginlinkerror

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewParameter
import io.element.android.appconfig.AuthenticationConfig
import io.element.android.features.login.api.LoginLinkError
import io.element.android.features.login.impl.R
import io.element.android.libraries.designsystem.atomic.pages.FlowStepPage
import io.element.android.libraries.designsystem.components.BigIcon
import io.element.android.libraries.designsystem.preview.ElementPreview
import io.element.android.libraries.designsystem.preview.PreviewsDayNight
import io.element.android.libraries.designsystem.theme.components.Button
import io.element.android.libraries.designsystem.theme.components.TextButton
import io.element.android.libraries.ui.strings.CommonStrings

/**
 * Screen displayed when a login link cannot be used.
 *
 * @param error the reason why the login link cannot be used.
 * @param onOpenGooglePlay invoked with the application id to open in Google Play, when Element Pro is required.
 * @param onDone invoked when the user closes the screen.
 * @param modifier the modifier to apply to this layout.
 */
@Composable
fun LoginLinkErrorView(
    error: LoginLinkError,
    onOpenGooglePlay: (applicationId: String) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onDone)
    FlowStepPage(
        modifier = modifier,
        iconStyle = BigIcon.Style.AlertSolid,
        title = title(error),
        subTitle = subtitle(error),
        buttons = {
            if (error is LoginLinkError.ElementProRequired) {
                Button(
                    modifier = Modifier.fillMaxWidth(),
                    text = stringResource(R.string.screen_change_server_error_element_pro_required_action_android),
                    onClick = { onOpenGooglePlay(error.applicationId) },
                )
                TextButton(
                    modifier = Modifier.fillMaxWidth(),
                    text = stringResource(CommonStrings.action_cancel),
                    onClick = onDone,
                )
            } else {
                Button(
                    modifier = Modifier.fillMaxWidth(),
                    text = stringResource(CommonStrings.action_ok),
                    onClick = onDone,
                )
            }
        },
    )
}

@Composable
@ReadOnlyComposable
private fun title(error: LoginLinkError): String = when (error) {
    is LoginLinkError.AccountLimitReached -> {
        val maxNumberOfAccounts = if (error.isMultiAccountEnabled) AuthenticationConfig.MAX_NUMBER_OF_ACCOUNTS else 1
        pluralStringResource(R.plurals.screen_multi_account_limit_title, maxNumberOfAccounts, maxNumberOfAccounts)
    }
    is LoginLinkError.UnauthorizedAccountProvider -> {
        stringResource(R.string.screen_change_server_error_unauthorized_homeserver_title, error.accountProviderTitle)
    }
    is LoginLinkError.ElementProRequired -> {
        stringResource(R.string.screen_change_server_error_element_pro_required_title)
    }
}

@Composable
@ReadOnlyComposable
private fun subtitle(error: LoginLinkError): String = when (error) {
    is LoginLinkError.AccountLimitReached -> if (error.isMultiAccountEnabled) {
        stringResource(R.string.screen_multi_account_limit_subtitle)
    } else {
        stringResource(R.string.screen_multi_account_limit_subtitle_disabled)
    }
    is LoginLinkError.UnauthorizedAccountProvider -> {
        stringResource(R.string.screen_change_server_error_unauthorized_homeserver_content, error.allowedAccountProviderTitles.joinToString())
    }
    is LoginLinkError.ElementProRequired -> {
        stringResource(R.string.screen_change_server_error_element_pro_required_message, error.accountProviderTitle)
    }
}

@PreviewsDayNight
@Composable
internal fun LoginLinkErrorViewPreview(@PreviewParameter(LoginLinkErrorPreviewParam::class) error: LoginLinkError) = ElementPreview {
    LoginLinkErrorView(
        error = error,
        onOpenGooglePlay = {},
        onDone = {},
    )
}
