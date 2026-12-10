/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2024, 2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import io.element.android.libraries.matrix.api.room.BaseRoom
import io.element.android.libraries.matrix.api.room.MessageEventType
import io.element.android.libraries.matrix.api.room.powerlevels.RoomPermissions
import io.element.android.libraries.matrix.api.room.powerlevels.permissionsAsState

/**
 * Represents the permissions a user has in a room.
 * It's dependent of the user's power level in the room.
 */
data class UserEventPermissions(
    val canRedactOwn: Boolean,
    val canRedactOther: Boolean,
    val canSendMessage: Boolean,
    val canSendReaction: Boolean,
    val canPinUnpin: Boolean,
) {
    companion object {
        val DEFAULT = UserEventPermissions(
            canRedactOwn = true,
            canRedactOther = false,
            canSendMessage = true,
            canSendReaction = true,
            canPinUnpin = false
        )
    }
}

/**
 * Observe the [UserEventPermissions] of the current user in the room.
 * They are updated when the power levels or the encryption state of the room change.
 */
@Composable
fun BaseRoom.userEventPermissionsAsState(): State<UserEventPermissions> {
    return permissionsAsState(UserEventPermissions.DEFAULT) { perms ->
        perms.userEventPermissions(isEncrypted = info().isEncrypted == true)
    }
}

/**
 * Compute the [UserEventPermissions] from the [RoomPermissions].
 * @param isEncrypted whether the room is encrypted. In encrypted rooms messages are sent as `m.room.encrypted`,
 * which is the only event type the homeserver checks the power level of.
 */
private fun RoomPermissions.userEventPermissions(isEncrypted: Boolean): UserEventPermissions {
    return UserEventPermissions(
        canRedactOwn = canOwnUserRedactOwn(),
        canRedactOther = canOwnUserRedactOther(),
        canSendMessage = canOwnUserSendMessage(
            if (isEncrypted) MessageEventType.RoomEncrypted else MessageEventType.RoomMessage
        ),
        canSendReaction = canOwnUserSendMessage(MessageEventType.Reaction),
        canPinUnpin = canOwnUserPinUnpin()
    )
}
