/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.pushproviders.test

import io.element.android.libraries.matrix.api.core.SessionId
import io.element.android.libraries.pushproviders.api.BackgroundSyncSessions
import kotlinx.coroutines.flow.MutableStateFlow

class FakeBackgroundSyncSessions(
    initialSessionIds: Set<SessionId> = emptySet(),
) : BackgroundSyncSessions {
    override val sessionIds = MutableStateFlow(initialSessionIds)
}
