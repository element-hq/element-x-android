/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.location.impl.live

import dev.zacsweers.metro.ContributesBinding
import io.element.android.features.location.api.live.ActiveLiveLocationShareManager
import io.element.android.libraries.di.SessionScope
import io.element.android.libraries.matrix.api.core.RoomId
import io.element.android.libraries.matrix.api.core.SessionId
import kotlinx.coroutines.flow.StateFlow
import kotlin.time.Duration

/**
 * Stateless view of [LiveLocationShareEngine] for a session. The shares are owned by the engine,
 * so creating this class again, for instance when switching account, has no effect on them.
 */
@ContributesBinding(SessionScope::class)
class SessionActiveLiveLocationShareManager(
    private val sessionId: SessionId,
    private val engine: LiveLocationShareEngine,
) : ActiveLiveLocationShareManager {
    override val sharingRoomIds: StateFlow<Set<RoomId>> = engine.sharingRoomIds(sessionId)

    override suspend fun startShare(roomId: RoomId, duration: Duration): Result<Unit> {
        return engine.startShare(sessionId, roomId, duration)
    }

    override suspend fun stopShare(roomId: RoomId): Result<Unit> {
        return engine.stopShare(sessionId, roomId)
    }
}
