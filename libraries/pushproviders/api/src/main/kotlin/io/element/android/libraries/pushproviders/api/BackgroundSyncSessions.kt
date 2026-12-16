/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.pushproviders.api

import io.element.android.libraries.matrix.api.core.SessionId
import kotlinx.coroutines.flow.StateFlow

/**
 * The sessions receiving their notifications through the background sync push provider rather than a push gateway.
 * Their sync must keep running while the app is in background, since nothing else would deliver their notifications.
 */
interface BackgroundSyncSessions {
    /**
     * The ids of the sessions which selected the background sync push provider.
     */
    val sessionIds: StateFlow<Set<SessionId>>
}
