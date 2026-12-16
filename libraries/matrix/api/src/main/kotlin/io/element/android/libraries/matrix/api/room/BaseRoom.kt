/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.api.room

import io.element.android.libraries.matrix.api.core.EventId
import io.element.android.libraries.matrix.api.core.RoomId
import io.element.android.libraries.matrix.api.core.SessionId
import io.element.android.libraries.matrix.api.core.ThreadId
import io.element.android.libraries.matrix.api.core.UserId
import io.element.android.libraries.matrix.api.room.draft.ComposerDraft
import io.element.android.libraries.matrix.api.room.powerlevels.RoomPermissions
import io.element.android.libraries.matrix.api.room.powerlevels.RoomPowerLevelsValues
import io.element.android.libraries.matrix.api.room.tombstone.PredecessorRoom
import io.element.android.libraries.matrix.api.roomdirectory.RoomVisibility
import io.element.android.libraries.matrix.api.timeline.ReceiptType
import io.element.android.libraries.matrix.api.timeline.Timeline
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import java.io.Closeable

/**
 * This interface represents the common functionality for a local room, whether it's joined, invited, knocked, or left.
 */
interface BaseRoom : Closeable {
    /**
     * The session id of the current user.
     */
    val sessionId: SessionId

    /**
     * The id of the room.
     */
    val roomId: RoomId

    /**
     * The coroutine scope that will handle all jobs related to this room.
     */
    val roomCoroutineScope: CoroutineScope

    /**
     * The current loaded members as a StateFlow.
     * Initial value is [RoomMembersState.Unknown].
     * To update them you should call [updateMembers].
     */
    val membersStateFlow: StateFlow<RoomMembersState>

    /**
     * A flow that emits the current [RoomInfo] state.
     */
    val roomInfoFlow: StateFlow<RoomInfo>

    /**
     * A flow that emits each time the `m.room.power_levels` state event of the room is updated.
     * Note that [RoomInfo.roomPowerLevels] does not contain the power levels required for each event type,
     * so [roomInfoFlow] may not emit when only those values change.
     */
    val powerLevelsUpdates: Flow<Unit>

    /**
     * Get the latest room info we have received from the SDK stream.
     */
    fun info(): RoomInfo = roomInfoFlow.value

    /**
     * Returns whether the [BaseRoom] is a DM, with an updated state from the latest [RoomInfo].
     */
    fun isDm() = roomInfoFlow.value.isDm

    /**
     * The room this one replaced when it was upgraded, or `null` if this room has no predecessor.
     * Errors are swallowed and reported as `null`.
     */
    fun predecessorRoom(): PredecessorRoom?

    /**
     * Try to load the room members and update the membersFlow.
     * The first call may serve members from the local cache before the server response arrives; later calls always go to the server.
     */
    suspend fun updateMembers()

    /**
     * Get the members of the room. Note: generally this should not be used, please use
     * [membersStateFlow] and [updateMembers] instead.
     *
     * @param limit the maximum number of members to return.
     */
    suspend fun getMembers(limit: Int = 5): Result<List<RoomMember>>

    /**
     * Will return an updated member or an error.
     *
     * @param userId the member to fetch.
     */
    suspend fun getUpdatedMember(userId: UserId): Result<RoomMember>

    /**
     * Gets the direct room member, if any.
     * This is a convenience method for getting the other member in a direct message room.
     * Returns null if the room is not a dm or if the member cannot be found.
     */
    suspend fun getDirectRoomMember(): RoomMember?

    /**
     * Adds the room to the sync subscription list.
     */
    suspend fun subscribeToSync()

    /**
     * Gets the power levels of the room.
     */
    suspend fun powerLevels(): Result<RoomPowerLevelsValues>

    /**
     * Gets the role of the user with the provided [userId] in the room.
     *
     * @param userId the member whose role is requested.
     */
    suspend fun userRole(userId: UserId): Result<RoomMember.Role>

    /**
     * Gets the permissions of the room.
     */
    suspend fun roomPermissions(): Result<RoomPermissions>

    /**
     * Gets the display name of the user with the provided [userId] in the room.
     *
     * @param userId the member whose room specific display name is requested.
     */
    suspend fun userDisplayName(userId: UserId): Result<String?>

    /**
     * Gets the avatar of the user with the provided [userId] in the room.
     *
     * @param userId the member whose room specific avatar is requested.
     */
    suspend fun userAvatarUrl(userId: UserId): Result<String?>

    /**
     * Leaves and forgets the room. Only joined, invited or knocked rooms can be left.
     */
    suspend fun leave(): Result<Unit>

    /**
     * Joins the room. Only invited rooms can be joined.
     */
    suspend fun join(): Result<Unit>

    /**
     * Forgets about the room, removing it from the server and the local cache. Only left and banned rooms can be forgotten.
     */
    suspend fun forget(): Result<Unit>

    /**
     * Sets the room as favorite or not, based on the [isFavorite] parameter.
     *
     * @param isFavorite true to mark the room as favorite, false to remove the flag.
     */
    suspend fun setIsFavorite(isFavorite: Boolean): Result<Unit>

    /**
     * Mark the room as read by trying to attach an unthreaded read receipt to the latest room event.
     *
     * Note this will instantiate a new timeline, which is an expensive operation.
     * Prefer using [Timeline.markAsRead] instead when possible.
     *
     * @param receiptType The type of receipt to send.
     */
    suspend fun markAsRead(receiptType: ReceiptType): Result<Unit>

    /**
     * Sets a flag on the room to indicate that the user has explicitly marked it as unread, or reverts the flag.
     * @param isUnread true to mark the room as unread, false to remove the flag.
     */
    suspend fun setUnreadFlag(isUnread: Boolean): Result<Unit>

    /**
     * Get the permalink for the room.
     */
    suspend fun getPermalink(): Result<String>

    /**
     * Get the permalink for the provided [eventId].
     * @param eventId The event id to get the permalink for.
     * @return The permalink, or a failure.
     */
    suspend fun getPermalinkFor(eventId: EventId): Result<String>

    /**
     * Get the link for the room, using the `matrix:` scheme.
     */
    suspend fun getMatrixUri(): Result<String>

    /**
     * Get the link for the provided [eventId], using the `matrix:` scheme.
     * @param eventId The event id to get the link for.
     * @return The link, or a failure.
     */
    suspend fun getMatrixUriFor(eventId: EventId): Result<String>

    /**
     * Returns the visibility for this room in the room directory.
     * If the room is not published, the result will be [RoomVisibility.Private].
     */
    suspend fun getRoomVisibility(): Result<RoomVisibility>

    /**
     * Returns whether this room is encrypted, based on the latest encryption state known to the SDK rather than on the cached [RoomInfo].
     */
    suspend fun getUpdatedIsEncrypted(): Result<Boolean>

    /**
     * Store the given `ComposerDraft` in the state store of this room.
     *
     * @param composerDraft the unsent message content to remember.
     * @param threadRoot the thread the draft belongs to, or `null` for the main timeline.
     */
    suspend fun saveComposerDraft(composerDraft: ComposerDraft, threadRoot: ThreadId?): Result<Unit>

    /**
     * Retrieve the `ComposerDraft` stored in the state store for this room.
     *
     * @param threadRoot the thread whose draft is requested, or `null` for the main timeline.
     */
    suspend fun loadComposerDraft(threadRoot: ThreadId?): Result<ComposerDraft?>

    /**
     * Clear the `ComposerDraft` stored in the state store for this room.
     *
     * @param threadRoot the thread whose draft should be cleared, or `null` for the main timeline.
     */
    suspend fun clearComposerDraft(threadRoot: ThreadId?): Result<Unit>

    /**
     * Reports a room as inappropriate to the server.
     * The caller is not required to be joined to the room to report it.
     * @param reason - The reason the room is being reported.
     */
    suspend fun reportRoom(reason: String?): Result<Unit>

    /**
     * Declines the incoming call advertised by the given notification, letting the other devices of the room know.
     *
     * @param notificationEventId the id of the call notification event being declined.
     */
    suspend fun declineCall(notificationEventId: EventId): Result<Unit>

    /**
     * Emits the id of each user who declines the call advertised by the given notification.
     * Used to stop ringing once the callee has declined from another device.
     *
     * @param notificationEventId the id of the call notification event to watch.
     */
    fun subscribeToCallDecline(notificationEventId: EventId): Flow<UserId>

    /**
     * Returns the id of the thread the given event belongs to, fetching the event from the server if it is not cached locally.
     *
     * @param eventId the event whose thread is requested.
     * @return the thread root id, or `null` if the event is not part of a thread.
     */
    suspend fun threadRootIdForEvent(eventId: EventId): Result<ThreadId?>

    /**
     * Destroy the room and release all resources associated to it.
     */
    fun destroy()

    /** Same as [destroy], so that a room can be used with `use { }`. */
    override fun close() = destroy()
}
