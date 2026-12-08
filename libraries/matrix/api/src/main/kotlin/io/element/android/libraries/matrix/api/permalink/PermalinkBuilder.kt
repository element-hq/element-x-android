/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.api.permalink

import io.element.android.libraries.matrix.api.core.RoomAlias
import io.element.android.libraries.matrix.api.core.UserId

/**
 * Builds permalinks, which are the links to a user or a room; see [PermalinkParser] for the other direction.
 * To build links to share outside of the application, use [ShareableLinkBuilder].
 */
interface PermalinkBuilder {
    /**
     * Builds a `matrix.to` permalink to a user, failing with [PermalinkBuilderError.InvalidData] when the id is malformed.
     *
     * @param userId the user to link to.
     */
    fun permalinkForUser(userId: UserId): Result<String>

    /**
     * Builds a `matrix.to` permalink to a room from its alias, failing with [PermalinkBuilderError.InvalidData] when the alias is malformed.
     *
     * @param roomAlias the room alias to link to.
     */
    fun permalinkForRoomAlias(roomAlias: RoomAlias): Result<String>

    /**
     * Builds a link to a user using the `matrix:` scheme, failing with [PermalinkBuilderError.InvalidData] when the id is malformed.
     *
     * @param userId the user to link to.
     */
    fun matrixUriForUser(userId: UserId): Result<String>

    /**
     * Builds a link to a room from its alias using the `matrix:` scheme, failing with [PermalinkBuilderError.InvalidData] when the alias is malformed.
     *
     * @param roomAlias the room alias to link to.
     */
    fun matrixUriForRoomAlias(roomAlias: RoomAlias): Result<String>
}

sealed class PermalinkBuilderError : Throwable() {
    data object InvalidData : PermalinkBuilderError()
}
