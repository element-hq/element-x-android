/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.api.permalink

import io.element.android.libraries.matrix.api.core.RoomAlias
import io.element.android.libraries.matrix.api.core.UserId

/**
 * Builds the links of the mentions inserted in the messages sent by the user.
 * Depending on the configuration, the links use the `matrix:` scheme or are `matrix.to` permalinks.
 */
interface MentionLinkBuilder {
    /**
     * Builds the link of a mention of the given [userId].
     */
    fun forUser(userId: UserId): Result<String>

    /**
     * Builds the link of a mention of the room with the given [roomAlias].
     */
    fun forRoomAlias(roomAlias: RoomAlias): Result<String>
}
