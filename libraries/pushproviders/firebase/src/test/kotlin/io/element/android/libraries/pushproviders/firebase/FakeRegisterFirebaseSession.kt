/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.pushproviders.firebase

import io.element.android.tests.testutils.lambda.lambdaError

class FakeRegisterFirebaseSession(
    private val registerResult: () -> Result<Unit> = { lambdaError() }
) : RegisterFirebaseSession {
    override suspend fun invoke(): Result<Unit> {
        return registerResult()
    }
}
