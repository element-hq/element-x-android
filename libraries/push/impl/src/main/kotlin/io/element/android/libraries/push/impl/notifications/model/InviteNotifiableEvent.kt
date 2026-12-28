/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */
package io.element.android.libraries.push.impl.notifications.model

import io.element.android.libraries.matrix.api.core.EventId
import io.element.android.libraries.matrix.api.core.RoomId
import io.element.android.libraries.matrix.api.core.SessionId

data class InviteNotifiableEvent(
    override val sessionId: SessionId,
    override val roomId: RoomId,
    override val eventId: EventId,
    override val editedEventId: EventId?,
    override val canBeReplaced: Boolean,
    val roomName: String?,
    val noisy: Boolean,
    val title: String?,
    override val description: String,
    val type: String?,
    val timestamp: Long,
    val soundName: String?,
    override val isRedacted: Boolean = false,
    override val isUpdated: Boolean = false,
    /** Whether the Accept and Reject actions are displayed. Must be false if the user may have already joined the room, since Reject leaves the room. */
    val showActions: Boolean = true,
) : NotifiableEvent
