/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.location.impl.live

import io.element.android.libraries.matrix.api.core.RoomId
import io.element.android.libraries.matrix.api.core.SessionId
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Serialize the operations done on the live location share of a room (start, stop, restore), so that they cannot interleave.
 */
internal class LiveLocationRoomLocks {
    /**
     * A lock of a room. [users] is the number of coroutines holding or waiting for the lock, guarded by [locks].
     */
    private class RoomLock {
        val mutex = Mutex()
        var users = 0
    }

    /** Only contains the locks currently in use, guarded by itself. */
    private val locks = mutableMapOf<Pair<SessionId, RoomId>, RoomLock>()

    suspend fun <T> withLock(sessionId: SessionId, roomId: RoomId, block: suspend () -> T): T {
        val key = sessionId to roomId
        val lock = synchronized(locks) {
            locks.getOrPut(key) { RoomLock() }.also { it.users++ }
        }
        try {
            return lock.mutex.withLock { block() }
        } finally {
            synchronized(locks) {
                lock.users--
                if (lock.users == 0) locks.remove(key)
            }
        }
    }
}
