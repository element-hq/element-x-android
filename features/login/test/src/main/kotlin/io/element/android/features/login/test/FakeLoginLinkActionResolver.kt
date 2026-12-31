/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.login.test

import io.element.android.features.login.api.LoginLinkAction
import io.element.android.features.login.api.LoginLinkActionResolver
import io.element.android.features.login.api.LoginParams
import io.element.android.tests.testutils.lambda.lambdaError

class FakeLoginLinkActionResolver(
    private val resolveResult: (LoginParams) -> LoginLinkAction = { lambdaError() },
) : LoginLinkActionResolver {
    override suspend fun resolve(params: LoginParams): LoginLinkAction = resolveResult(params)
}
