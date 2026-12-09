/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.api.permalink

import io.element.android.libraries.matrix.api.core.EventId
import io.element.android.libraries.matrix.api.core.UserId
import io.element.android.libraries.matrix.api.room.BaseRoom

/**
 * Builds the links to a user, a room or an event which are shared outside of the application,
 * for instance copied to the clipboard or sent to another application.
 * Depending on the configuration, the links use the `matrix:` scheme or are `matrix.to` permalinks.
 */
interface ShareableLinkBuilder {
    /**
     * Builds a link to share for the given [userId].
     */
    suspend fun forUser(userId: UserId): Result<String>

    /**
     * Builds a link to share for the given [room].
     */
    suspend fun forRoom(room: BaseRoom): Result<String>

    /**
     * Builds a link to share for the event [eventId] in the given [room].
     */
    suspend fun forEvent(room: BaseRoom, eventId: EventId): Result<String>
}
