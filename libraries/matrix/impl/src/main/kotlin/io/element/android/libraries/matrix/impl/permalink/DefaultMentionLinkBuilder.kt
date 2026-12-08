/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.impl.permalink

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.SingleIn
import io.element.android.libraries.core.meta.BuildMeta
import io.element.android.libraries.di.annotations.AppCoroutineScope
import io.element.android.libraries.featureflag.api.FeatureFlagService
import io.element.android.libraries.featureflag.api.FeatureFlags
import io.element.android.libraries.matrix.api.core.RoomAlias
import io.element.android.libraries.matrix.api.core.UserId
import io.element.android.libraries.matrix.api.permalink.MentionLinkBuilder
import io.element.android.libraries.matrix.api.permalink.PermalinkBuilder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
class DefaultMentionLinkBuilder(
    private val permalinkBuilder: PermalinkBuilder,
    featureFlagService: FeatureFlagService,
    buildMeta: BuildMeta,
    @AppCoroutineScope appCoroutineScope: CoroutineScope,
) : MentionLinkBuilder {
    // Mention links are built from non-suspending code, so keep the value of the feature flag at hand.
    private val useMatrixScheme: StateFlow<Boolean> = featureFlagService.isFeatureEnabledFlow(FeatureFlags.MatrixSchemeLinks)
        .stateIn(
            scope = appCoroutineScope,
            started = SharingStarted.Eagerly,
            initialValue = FeatureFlags.MatrixSchemeLinks.defaultValue(buildMeta),
        )

    override fun forUser(userId: UserId): Result<String> {
        return if (useMatrixScheme.value) {
            permalinkBuilder.matrixUriForUser(userId)
        } else {
            permalinkBuilder.permalinkForUser(userId)
        }
    }

    override fun forRoomAlias(roomAlias: RoomAlias): Result<String> {
        return if (useMatrixScheme.value) {
            permalinkBuilder.matrixUriForRoomAlias(roomAlias)
        } else {
            permalinkBuilder.permalinkForRoomAlias(roomAlias)
        }
    }
}
