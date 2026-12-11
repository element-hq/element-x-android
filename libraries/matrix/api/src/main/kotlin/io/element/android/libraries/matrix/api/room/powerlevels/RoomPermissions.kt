/*
 * Copyright (c) 2025 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.api.room.powerlevels

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import io.element.android.libraries.matrix.api.core.UserId
import io.element.android.libraries.matrix.api.room.BaseRoom
import io.element.android.libraries.matrix.api.room.MessageEventType
import io.element.android.libraries.matrix.api.room.StateEventType
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart

/**
 * Provides information about the permissions of users in a room.
 */
interface RoomPermissions : AutoCloseable {
    /**
     * Returns true if the current user is able to ban from the room.
     */
    fun canOwnUserBan(): Boolean

    /**
     * Returns true if the current user is able to invite in the room.
     */
    fun canOwnUserInvite(): Boolean

    /**
     * Returns true if the current user is able to kick from the room.
     */
    fun canOwnUserKick(): Boolean

    /**
     * Returns true if the current user is able to pin or unpin events in the
     * room.
     */
    fun canOwnUserPinUnpin(): Boolean

    /**
     * Returns true if the current user user is able to redact messages of
     * other users in the room.
     */
    fun canOwnUserRedactOther(): Boolean

    /**
     * Returns true if the current user is able to redact their own messages in
     * the room.
     */
    fun canOwnUserRedactOwn(): Boolean

    /**
     * Returns true if the current user is able to send a specific message type
     * in the room.
     *
     * @param message the kind of message the caller wants to send.
     */
    fun canOwnUserSendMessage(message: MessageEventType): Boolean

    /**
     * Returns true if the current user is able to send a specific state event
     * type in the room.
     *
     * @param stateEvent the kind of state event the caller wants to send.
     */
    fun canOwnUserSendState(stateEvent: StateEventType): Boolean

    /**
     * Returns true if the current user is able to trigger a notification in
     * the room.
     */
    fun canOwnUserTriggerRoomNotification(): Boolean

    /**
     * Returns true if the user with the given userId is able to ban in the
     * room.
     *
     * @param userId the member whose ability is checked.
     */
    fun canUserBan(userId: UserId): Boolean

    /**
     * Returns true if the user with the given userId is able to invite in the
     * room.
     *
     * @param userId the member whose ability is checked.
     */
    fun canUserInvite(userId: UserId): Boolean

    /**
     * Returns true if the user with the given userId is able to kick in the
     * room.
     *
     * @param userId the member whose ability is checked.
     */
    fun canUserKick(userId: UserId): Boolean

    /**
     * Returns true if the user with the given userId is able to pin or unpin
     * events in the room.
     *
     * @param userId the member whose ability is checked.
     */
    fun canUserPinUnpin(userId: UserId): Boolean

    /**
     * Returns true if the user with the given userId is able to redact
     * messages of other users in the room.
     *
     * @param userId the member whose ability is checked.
     */
    fun canUserRedactOther(userId: UserId): Boolean

    /**
     * Returns true if the user with the given userId is able to redact
     * their own messages in the room.
     *
     * @param userId the member whose ability is checked.
     */
    fun canUserRedactOwn(userId: UserId): Boolean

    /**
     * Returns true if the user with the given userId is able to send a
     * specific message type in the room.
     *
     * @param userId the member whose ability is checked.
     * @param message the kind of message to check.
     */
    fun canUserSendMessage(userId: UserId, message: MessageEventType): Boolean

    /**
     * Returns true if the user with the given userId is able to send a
     * specific state event type in the room.
     *
     * @param userId the member whose ability is checked.
     * @param stateEvent the kind of state event to check.
     */
    fun canUserSendState(userId: UserId, stateEvent: StateEventType): Boolean

    /**
     * Returns true if the user with the given userId is able to trigger a
     * notification in the room.
     *
     * The call may fail if there is an error in getting the power levels.
     *
     * @param userId the member whose ability is checked.
     */
    fun canUserTriggerRoomNotification(userId: UserId): Boolean
}

/**
 * Returns true if the current user can edit roles and permissions in the room ie. can send
 * a power levels state event.
 */
fun RoomPermissions.canEditRolesAndPermissions(): Boolean {
    return canOwnUserSendState(StateEventType.RoomPowerLevels)
}

/**
 * Returns true if the current user can start a call in the room ie. can send
 * a call member state event.
 */
fun RoomPermissions.canCall(): Boolean {
    return canOwnUserSendState(StateEventType.CallMember)
}

fun <T> Result<RoomPermissions>.use(default: T, block: (RoomPermissions) -> T): T {
    return fold(
        onSuccess = { perms ->
            perms.use(block)
        },
        onFailure = {
            default
        }
    )
}

@OptIn(ExperimentalCoroutinesApi::class)
fun <T> BaseRoom.permissionsFlow(default: T, block: (RoomPermissions) -> T): Flow<T> {
    return roomInfoFlow
        .map { info -> info.privilegedCreatorRole && sessionId in info.creators }
        .distinctUntilChanged()
        .flatMapLatest { isPrivilegedCreator ->
            if (isPrivilegedCreator) {
                // Privileged creators have all the permissions, no need to observe the power levels changes.
                flowOf(Unit)
            } else {
                val roomInfoKeyFlow = roomInfoFlow
                    // Also recompute when the encryption state changes, since it affects which event type is checked to send messages.
                    .map { info -> info.roomPowerLevels.hashCode() to info.isEncrypted }
                    .distinctUntilChanged()
                // RoomInfo.roomPowerLevels does not contain the power levels required for each event type (e.g. m.room.message),
                // so also recompute the permissions each time the m.room.power_levels state event is updated.
                val powerLevelsEventFlow = powerLevelsUpdates.onStart { emit(Unit) }
                combine(roomInfoKeyFlow, powerLevelsEventFlow) { _, _ -> }
            }
        }
        .map {
            roomPermissions().use(default, block)
        }
        .distinctUntilChanged()
}

@Composable
fun <T> BaseRoom.permissionsAsState(default: T, block: (RoomPermissions) -> T): State<T> {
    return remember(this, default, block) {
        permissionsFlow(default, block)
    }.collectAsState(default)
}
