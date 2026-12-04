/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.impl.permalink

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import io.element.android.libraries.featureflag.api.FeatureFlagService
import io.element.android.libraries.featureflag.api.FeatureFlags
import io.element.android.libraries.matrix.api.core.EventId
import io.element.android.libraries.matrix.api.core.UserId
import io.element.android.libraries.matrix.api.permalink.PermalinkBuilder
import io.element.android.libraries.matrix.api.permalink.ShareableLinkBuilder
import io.element.android.libraries.matrix.api.room.BaseRoom

@ContributesBinding(AppScope::class)
class DefaultShareableLinkBuilder(
    private val permalinkBuilder: PermalinkBuilder,
    private val featureFlagService: FeatureFlagService,
) : ShareableLinkBuilder {
    override suspend fun forUser(userId: UserId): Result<String> {
        return if (useMatrixScheme()) {
            permalinkBuilder.matrixUriForUser(userId)
        } else {
            permalinkBuilder.permalinkForUser(userId)
        }
    }

    override suspend fun forRoom(room: BaseRoom): Result<String> {
        return if (useMatrixScheme()) {
            room.getMatrixUri()
        } else {
            room.getPermalink()
        }
    }

    override suspend fun forEvent(room: BaseRoom, eventId: EventId): Result<String> {
        return if (useMatrixScheme()) {
            room.getMatrixUriFor(eventId)
        } else {
            room.getPermalinkFor(eventId)
        }
    }

    private suspend fun useMatrixScheme(): Boolean {
        return featureFlagService.isFeatureEnabled(FeatureFlags.MatrixSchemeLinks)
    }
}
