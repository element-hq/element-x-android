/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.test.permalink

import io.element.android.libraries.matrix.api.core.EventId
import io.element.android.libraries.matrix.api.core.UserId
import io.element.android.libraries.matrix.api.permalink.ShareableLinkBuilder
import io.element.android.libraries.matrix.api.room.BaseRoom
import io.element.android.tests.testutils.lambda.lambdaError

class FakeShareableLinkBuilder(
    private val forUserLambda: (UserId) -> Result<String> = { lambdaError() },
    private val forRoomLambda: (BaseRoom) -> Result<String> = { lambdaError() },
    private val forEventLambda: (BaseRoom, EventId) -> Result<String> = { _, _ -> lambdaError() },
) : ShareableLinkBuilder {
    override suspend fun forUser(userId: UserId): Result<String> {
        return forUserLambda(userId)
    }

    override suspend fun forRoom(room: BaseRoom): Result<String> {
        return forRoomLambda(room)
    }

    override suspend fun forEvent(room: BaseRoom, eventId: EventId): Result<String> {
        return forEventLambda(room, eventId)
    }
}
