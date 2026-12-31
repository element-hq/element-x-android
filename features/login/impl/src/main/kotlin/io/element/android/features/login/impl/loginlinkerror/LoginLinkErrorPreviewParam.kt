/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.login.impl.loginlinkerror

import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import io.element.android.features.login.api.LoginLinkError

internal class LoginLinkErrorPreviewParam : PreviewParameterProvider<LoginLinkError> {
    override val values: Sequence<LoginLinkError> = sequenceOf(
        LoginLinkError.AccountLimitReached(isMultiAccountEnabled = true),
        LoginLinkError.AccountLimitReached(isMultiAccountEnabled = false),
        LoginLinkError.UnauthorizedAccountProvider(
            accountProviderTitle = "example.org",
            allowedAccountProviderTitles = listOf("element.io", "matrix.org"),
        ),
        LoginLinkError.ElementProRequired(
            accountProviderTitle = "example.org",
            applicationId = "io.element.enterprise",
        ),
    )
}
