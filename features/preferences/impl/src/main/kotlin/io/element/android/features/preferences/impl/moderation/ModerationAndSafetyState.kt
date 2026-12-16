/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.preferences.impl.moderation

data class ModerationAndSafetyState(
    val isSharePresenceEnabled: Boolean,
    val isP2pDiscoverable: Boolean,
    val mediaPreviewConfigState: MediaPreviewConfigState,
    val numberOfBlockedUsers: Int,
    val eventSink: (ModerationAndSafetyEvent) -> Unit
) {
    val showBlockedUsersItem = numberOfBlockedUsers > 0
}
