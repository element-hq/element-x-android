/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.pushproviders.backgroundsync

import io.element.android.libraries.matrix.api.core.SessionId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

class InMemoryBackgroundSyncStore(
    initialSessionIds: Set<SessionId> = emptySet(),
) : BackgroundSyncStore {
    override val sessionIds = MutableStateFlow(initialSessionIds)

    override fun add(sessionId: SessionId) = sessionIds.update { it + sessionId }

    override fun remove(sessionId: SessionId) = sessionIds.update { it - sessionId }
}
