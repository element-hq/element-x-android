/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.impl.room

import io.element.android.libraries.core.coroutine.CoroutineDispatchers
import io.element.android.libraries.core.coroutine.childScope
import io.element.android.libraries.core.extensions.runCatchingExceptions
import io.element.android.libraries.matrix.api.core.DeviceId
import io.element.android.libraries.matrix.api.core.EventId
import io.element.android.libraries.matrix.api.core.RoomId
import io.element.android.libraries.matrix.api.core.SessionId
import io.element.android.libraries.matrix.api.core.ThreadId
import io.element.android.libraries.matrix.api.core.UserId
import io.element.android.libraries.matrix.api.room.BaseRoom
import io.element.android.libraries.matrix.api.room.RoomInfo
import io.element.android.libraries.matrix.api.room.RoomMember
import io.element.android.libraries.matrix.api.room.RoomMembersState
import io.element.android.libraries.matrix.api.room.RoomMembershipObserver
import io.element.android.libraries.matrix.api.room.StateEventType
import io.element.android.libraries.matrix.api.room.draft.ComposerDraft
import io.element.android.libraries.matrix.api.room.powerlevels.RoomPermissions
import io.element.android.libraries.matrix.api.room.powerlevels.RoomPowerLevelsValues
import io.element.android.libraries.matrix.api.room.tombstone.PredecessorRoom
import io.element.android.libraries.matrix.api.roomdirectory.RoomVisibility
import io.element.android.libraries.matrix.api.timeline.ReceiptType
import io.element.android.libraries.matrix.impl.room.draft.into
import io.element.android.libraries.matrix.impl.room.member.RoomMemberListFetcher
import io.element.android.libraries.matrix.impl.room.member.RoomMemberMapper
import io.element.android.libraries.matrix.impl.room.powerlevels.RoomPowerLevelsValuesMapper
import io.element.android.libraries.matrix.impl.room.powerlevels.RustRoomPermissions
import io.element.android.libraries.matrix.impl.room.tombstone.map
import io.element.android.libraries.matrix.impl.roomdirectory.map
import io.element.android.libraries.matrix.impl.timeline.toRustReceiptType
import io.element.android.libraries.matrix.impl.util.mxCallbackFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.plus
import kotlinx.coroutines.withContext
import org.matrix.rustcomponents.sdk.CallDeclineListener
import org.matrix.rustcomponents.sdk.RoomStateEvent
import org.matrix.rustcomponents.sdk.RoomStateEventsListener
import org.matrix.rustcomponents.sdk.use
import timber.log.Timber
import uniffi.matrix_sdk_base.EncryptionState
import org.matrix.rustcomponents.sdk.Room as InnerRoom

class RustBaseRoom(
    override val sessionId: SessionId,
    internal val deviceId: DeviceId,
    internal val innerRoom: InnerRoom,
    coroutineDispatchers: CoroutineDispatchers,
    private val roomSyncSubscriber: RoomSyncSubscriber,
    private val roomMembershipObserver: RoomMembershipObserver,
    sessionCoroutineScope: CoroutineScope,
    roomInfoMapper: RoomInfoMapper,
    initialRoomInfo: RoomInfo,
) : BaseRoom {
    override val roomId = RoomId(innerRoom.id())

    // Create a dispatcher for all room methods...
    private val roomDispatcher = coroutineDispatchers.io.limitedParallelism(32)

    // ...except getMember methods as it could quickly fill the roomDispatcher...
    private val roomMembersDispatcher = coroutineDispatchers.io.limitedParallelism(8)

    internal val roomMemberListFetcher = RoomMemberListFetcher(innerRoom, roomMembersDispatcher)

    override val membersStateFlow: StateFlow<RoomMembersState> = roomMemberListFetcher.membersFlow

    override val roomCoroutineScope = sessionCoroutineScope.childScope(coroutineDispatchers.main, "RoomScope-$roomId")

    override val roomInfoFlow: StateFlow<RoomInfo> = innerRoom.roomInfoUpdates(coroutineDispatchers)
        .map { roomInfoMapper.map(it, isInvisible = initialRoomInfo.isInvisible, invisibleKeyAgreement = initialRoomInfo.invisibleKeyAgreement) }
        .stateIn(roomCoroutineScope + coroutineDispatchers.io, started = SharingStarted.Lazily, initialValue = initialRoomInfo)

    override val powerLevelsUpdates: Flow<Unit> = mxCallbackFlow {
        innerRoom.subscribeToStateEvents(
            StateEventType.RoomPowerLevels.map(),
            object : RoomStateEventsListener {
                override fun onUpdate(events: List<RoomStateEvent>) {
                    trySend(Unit)
                }
            },
        )
    }
        .buffer(Channel.CONFLATED)
        .flowOn(coroutineDispatchers.io)
        // Share a single SDK subscription between all the collectors
        .shareIn(roomCoroutineScope, started = SharingStarted.WhileSubscribed())

    override fun predecessorRoom(): PredecessorRoom? {
        return runCatchingExceptions { innerRoom.predecessorRoom()?.map() }
            .onFailure { Timber.e(it, "Could not get predecessor room") }
            .getOrNull()
    }

    override suspend fun subscribeToSync() = roomSyncSubscriber.subscribe(roomId)

    override suspend fun updateMembers() {
        val useCache = membersStateFlow.value is RoomMembersState.Unknown
        val source = if (useCache) {
            RoomMemberListFetcher.Source.CACHE_AND_SERVER
        } else {
            RoomMemberListFetcher.Source.SERVER
        }
        roomMemberListFetcher.fetchRoomMembers(source = source)
    }

    override suspend fun getMembers(limit: Int) = withContext(roomDispatcher) {
        runCatchingExceptions {
            innerRoom.membersFetchingGlobalProfiles().use {
                it.nextChunk(limit.toUInt()).orEmpty().map { roomMember ->
                    RoomMemberMapper.map(roomMember)
                }
            }
        }
    }

    override suspend fun getDirectRoomMember(): RoomMember? = withContext(roomDispatcher) {
        runCatchingExceptions {
            if (info().isDm) {
                innerRoom.membersNoSync().use { members ->
                    members.nextChunk(members.len())
                        ?.map(RoomMemberMapper::map)
                        ?.firstOrNull { roomMember -> !roomMember.isServiceMember && roomMember.userId != sessionId && roomMember.membership.isActive() }
                }
            } else {
                null
            }
        }.getOrNull()
    }

    override suspend fun getUpdatedMember(userId: UserId): Result<RoomMember> = withContext(roomDispatcher) {
        runCatchingExceptions {
            RoomMemberMapper.map(innerRoom.member(userId.value))
        }
    }

    override fun close() = destroy()

    override fun destroy() {
        innerRoom.destroy()
        roomCoroutineScope.cancel()
    }

    override suspend fun userDisplayName(userId: UserId): Result<String?> = withContext(roomDispatcher) {
        runCatchingExceptions {
            innerRoom.memberDisplayName(userId.value)
        }
    }

    override suspend fun userRole(userId: UserId): Result<RoomMember.Role> = withContext(roomDispatcher) {
        runCatchingExceptions {
            val powerLevel = roomInfoFlow.value.roomPowerLevels?.powerLevelOf(userId) ?: 0L
            RoomMemberMapper.mapRole(
                role = innerRoom.suggestedRoleForUser(userId.value),
                powerLevel = powerLevel,
            )
        }
    }

    override suspend fun powerLevels(): Result<RoomPowerLevelsValues> = withContext(roomDispatcher) {
        runCatchingExceptions {
            innerRoom.getPowerLevels().use {
                RoomPowerLevelsValuesMapper.map(it.values())
            }
        }
    }

    override suspend fun userAvatarUrl(userId: UserId): Result<String?> = withContext(roomDispatcher) {
        runCatchingExceptions {
            innerRoom.memberAvatarUrl(userId.value)
        }
    }

    override suspend fun leave(): Result<Unit> = withContext(roomDispatcher) {
        val membershipBeforeLeft = roomInfoFlow.value.currentUserMembership
        runCatchingExceptions {
            innerRoom.leave()
        }.onSuccess {
            roomMembershipObserver.notifyUserLeftRoom(
                roomId = roomId,
                isSpace = roomInfoFlow.value.isSpace,
                membershipBeforeLeft = membershipBeforeLeft,
            )
        }
    }

    override suspend fun join(): Result<Unit> = withContext(roomDispatcher) {
        runCatchingExceptions {
            innerRoom.join()
        }
    }

    override suspend fun forget(): Result<Unit> = withContext(roomDispatcher) {
        runCatchingExceptions {
            innerRoom.forget()
        }
    }

    override suspend fun roomPermissions(): Result<RoomPermissions> = withContext(roomDispatcher) {
        runCatchingExceptions {
            RustRoomPermissions(innerRoom.getPowerLevels())
        }
    }

    override suspend fun setIsFavorite(isFavorite: Boolean): Result<Unit> = withContext(roomDispatcher) {
        runCatchingExceptions {
            innerRoom.setIsFavourite(isFavorite, null)
        }
    }

    override suspend fun markAsRead(receiptType: ReceiptType): Result<Unit> = withContext(roomDispatcher) {
        runCatchingExceptions {
            innerRoom.markAsRead(receiptType.toRustReceiptType())
        }
    }

    override suspend fun setUnreadFlag(isUnread: Boolean): Result<Unit> = withContext(roomDispatcher) {
        runCatchingExceptions {
            innerRoom.setUnreadFlag(isUnread)
        }
    }

    override suspend fun getPermalink(): Result<String> = withContext(roomDispatcher) {
        runCatchingExceptions {
            innerRoom.matrixToPermalink()
        }
    }

    override suspend fun getPermalinkFor(eventId: EventId): Result<String> = withContext(roomDispatcher) {
        runCatchingExceptions {
            innerRoom.matrixToEventPermalink(eventId.value)
        }
    }

    override suspend fun getMatrixUri(): Result<String> = withContext(roomDispatcher) {
        runCatchingExceptions {
            innerRoom.matrixPermalink(join = false)
        }
    }

    override suspend fun getMatrixUriFor(eventId: EventId): Result<String> = withContext(roomDispatcher) {
        runCatchingExceptions {
            innerRoom.matrixEventPermalink(eventId.value)
        }
    }

    override suspend fun getRoomVisibility(): Result<RoomVisibility> = withContext(roomDispatcher) {
        runCatchingExceptions {
            innerRoom.getRoomVisibility().map()
        }
    }

    override suspend fun getUpdatedIsEncrypted(): Result<Boolean> = withContext(roomDispatcher) {
        runCatchingExceptions {
            innerRoom.latestEncryptionState() == EncryptionState.ENCRYPTED
        }
    }

    override suspend fun saveComposerDraft(composerDraft: ComposerDraft, threadRoot: ThreadId?): Result<Unit> = withContext(roomDispatcher) {
        runCatchingExceptions {
            Timber.d("saveComposerDraft: $composerDraft into $roomId for thread root: $threadRoot")
            innerRoom.saveComposerDraft(composerDraft.into(), threadRoot = threadRoot?.value)
        }
    }

    override suspend fun loadComposerDraft(threadRoot: ThreadId?): Result<ComposerDraft?> = withContext(roomDispatcher) {
        runCatchingExceptions {
            Timber.d("loadComposerDraft for $roomId with thread root: $threadRoot")
            innerRoom.loadComposerDraft(threadRoot?.value)?.into()
        }
    }

    override suspend fun clearComposerDraft(threadRoot: ThreadId?): Result<Unit> = withContext(roomDispatcher) {
        runCatchingExceptions {
            Timber.d("clearComposerDraft for $roomId with thread root: $threadRoot")
            innerRoom.clearComposerDraft(threadRoot = threadRoot?.value)
        }
    }

    override suspend fun reportRoom(reason: String?): Result<Unit> = withContext(roomDispatcher) {
        runCatchingExceptions {
            Timber.d("reportRoom $roomId")
            innerRoom.reportRoom(reason.orEmpty())
        }
    }

    override suspend fun declineCall(notificationEventId: EventId): Result<Unit> = withContext(roomDispatcher) {
        runCatchingExceptions {
            innerRoom.declineCall(notificationEventId.value)
        }
    }

    override fun subscribeToCallDecline(notificationEventId: EventId): Flow<UserId> = mxCallbackFlow {
        innerRoom.subscribeToCallDeclineEvents(notificationEventId.value, object : CallDeclineListener {
            override fun call(declinerUserId: String) {
                trySend(UserId(declinerUserId))
            }
        })
    }

    override suspend fun threadRootIdForEvent(eventId: EventId): Result<ThreadId?> = withContext(roomDispatcher) {
        runCatchingExceptions {
            innerRoom.loadOrFetchEvent(eventId.value).use {
                it.threadRootEventId()?.let(::ThreadId)
            }
        }
    }
}
