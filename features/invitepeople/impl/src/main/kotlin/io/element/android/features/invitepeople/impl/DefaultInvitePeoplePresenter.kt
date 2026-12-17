/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.invitepeople.impl

import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import dev.zacsweers.metro.ContributesBinding
import io.element.android.features.invitepeople.api.InvitePeopleEvent
import io.element.android.features.invitepeople.api.InvitePeoplePresenter
import io.element.android.features.invitepeople.api.InvitePeopleState
import io.element.android.libraries.core.direct.invisibleChatFailure
import io.element.android.libraries.architecture.AsyncAction
import io.element.android.libraries.architecture.AsyncData
import io.element.android.libraries.architecture.map
import io.element.android.libraries.architecture.runCatchingUpdatingState
import io.element.android.libraries.architecture.runUpdatingState
import io.element.android.libraries.core.coroutine.CoroutineDispatchers
import io.element.android.libraries.designsystem.theme.components.SearchBarResultState
import io.element.android.libraries.di.SessionScope
import io.element.android.libraries.di.annotations.SessionCoroutineScope
import io.element.android.libraries.matrix.api.MatrixClient
import io.element.android.libraries.matrix.api.core.RoomId
import io.element.android.libraries.matrix.api.core.UserId
import io.element.android.libraries.matrix.api.createroom.CreateRoomParameters
import io.element.android.libraries.matrix.api.createroom.RoomPreset
import io.element.android.libraries.matrix.api.encryption.identity.IdentityState
import io.element.android.libraries.matrix.api.room.JoinedRoom
import io.element.android.libraries.matrix.api.room.RoomMember
import io.element.android.libraries.matrix.api.room.RoomMembershipState
import io.element.android.libraries.matrix.api.room.filterMembers
import io.element.android.libraries.matrix.api.room.history.RoomHistoryVisibility
import io.element.android.libraries.matrix.api.room.join.JoinRule
import io.element.android.libraries.matrix.api.room.recent.getRecentDirectRooms
import io.element.android.libraries.matrix.api.roomdirectory.RoomVisibility
import io.element.android.libraries.matrix.api.user.MatrixUser
import io.element.android.libraries.ui.strings.CommonStrings
import io.element.android.libraries.usersearch.api.UserRepository
import io.element.android.services.apperror.api.AppErrorStateService
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.filterNot
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MAX_SUGGESTIONS_COUNT = 5

@AssistedInject
class DefaultInvitePeoplePresenter(
    @Assisted private val joinedRoom: JoinedRoom?,
    @Assisted private val roomId: RoomId,
    private val userRepository: UserRepository,
    private val coroutineDispatchers: CoroutineDispatchers,
    @SessionCoroutineScope private val sessionCoroutineScope: CoroutineScope,
    private val appErrorStateService: AppErrorStateService,
    private val matrixClient: MatrixClient,
) : InvitePeoplePresenter {
    @AssistedFactory
    @ContributesBinding(SessionScope::class)
    interface Factory : InvitePeoplePresenter.Factory {
        override fun create(joinedRoom: JoinedRoom?, roomId: RoomId): DefaultInvitePeoplePresenter
    }

    @Composable
    override fun present(): InvitePeopleState {
        val roomMembers = remember { mutableStateOf<AsyncData<ImmutableList<RoomMember>>>(AsyncData.Loading()) }
        val selectedUsers = remember { mutableStateOf<ImmutableList<MatrixUser>>(persistentListOf()) }
        val searchResults = remember { mutableStateOf<SearchBarResultState<ImmutableList<InvitableUser>>>(SearchBarResultState.Initial) }
        val queryState = rememberTextFieldState()
        var searchActive by rememberSaveable { mutableStateOf(false) }
        val showSearchLoader = rememberSaveable { mutableStateOf(false) }
        val sendInvitesAction = remember { mutableStateOf<AsyncAction<Unit>>(AsyncAction.Uninitialized) }
        val createRoomFromDmAction = remember { mutableStateOf<AsyncAction<RoomId>>(AsyncAction.Uninitialized) }

        val recentDirectRooms by produceState(emptyList(), roomMembers.value) {
            if (roomMembers.value.isSuccess()) {
                val activeMemberIds = roomMembers.value.dataOrNull().orEmpty()
                    .filter { it.membership.isActive() }
                    .mapTo(mutableSetOf()) { it.userId }

                value = matrixClient.getRecentDirectRooms()
                    .filterNot { it.matrixUser.userId in activeMemberIds }
                    .take(MAX_SUGGESTIONS_COUNT)
                    .toList()
            }
        }

        // Convert recent direct rooms to InvitableUser for display
        val suggestions by remember {
            derivedStateOf {
                recentDirectRooms.map { recentDirectRoom ->
                    InvitableUser(
                        matrixUser = recentDirectRoom.matrixUser,
                        isSelected = selectedUsers.value.containsUserId(recentDirectRoom.matrixUser.userId),
                        isAlreadyJoined = false,
                        isAlreadyInvited = false,
                        isUnresolved = false,
                    )
                }.toImmutableList()
            }
        }

        val room by produceState(if (joinedRoom != null) AsyncData.Success(joinedRoom) else AsyncData.Loading()) {
            if (joinedRoom == null) {
                val result = matrixClient.getJoinedRoom(roomId)
                value = if (result == null) {
                    AsyncData.Failure(Exception("Room not found"))
                } else {
                    AsyncData.Success(result)
                }
            }
        }

        val selectedUserIdentities = produceState(
            emptyMap<MatrixUser, IdentityState?>().toImmutableMap(),
            selectedUsers.value,
        ) {
            val selected = selectedUsers.value

            val cached = value
                .filterKeys { it in selected }

            val uncached = selected
                .filterNot(cached::containsKey)
                .associateWith { user ->
                    matrixClient.encryptionService
                        .getUserIdentity(user.userId, fallbackToServer = false)
                        .getOrNull()
                }

            value = (cached + uncached).toImmutableMap()
        }

        val unknownUsers by remember {
            derivedStateOf {
                selectedUserIdentities.value
                    .filterValues { it == null }
                    .keys
                    .toImmutableList()
            }
        }

        LaunchedEffect(room.isSuccess()) {
            room.dataOrNull()?.let {
                fetchMembers(it, roomMembers)
            }
        }
        val searchQuery = queryState.text.toString()
        LaunchedEffect(searchQuery, roomMembers) {
            performSearch(
                searchResults = searchResults,
                roomMembers = roomMembers,
                selectedUsers = selectedUsers,
                showSearchLoader = showSearchLoader,
                searchQuery = searchQuery
            )
        }

        fun handleEvent(event: InvitePeopleEvent) {
            when (event) {
                // Dedicated `when` for exhaustivity.
                is DefaultInvitePeopleEvent -> when (event) {
                    is DefaultInvitePeopleEvent.OnSearchActiveChanged -> {
                        searchActive = event.active
                        if (!event.active) {
                            queryState.clearText()
                        }
                    }

                    is DefaultInvitePeopleEvent.ToggleUser -> {
                        selectedUsers.toggleUser(event.user)
                        searchResults.updateSelection(selectedUsers.value)
                        // suggestions will automatically update via derivedStateOf when selectedUsers changes
                    }
                    is DefaultInvitePeopleEvent.DismissUnknownUsersModal -> {
                        sendInvitesAction.value = AsyncAction.Uninitialized
                    }
                    is DefaultInvitePeopleEvent.RemoveUnknownUsers -> {
                        val usersToRemove = selectedUsers.value.filter { unknownUsers.containsUserId(it.userId) }
                        usersToRemove.forEach { user ->
                            selectedUsers.toggleUser(user)
                        }
                        searchResults.updateSelection(selectedUsers.value)
                        sendInvitesAction.value = AsyncAction.Uninitialized
                    }
                }
                is InvitePeopleEvent.SendInvites -> {
                    if (unknownUsers.isNotEmpty() && sendInvitesAction.value !is ConfirmingUnknownUserInvitation) {
                        sendInvitesAction.value = ConfirmingUnknownUserInvitation(
                            unknownUsers
                        )
                    } else {
                        room.dataOrNull()?.let {
                            sessionCoroutineScope.launch {
                                if (it.isDm()) {
                                    createRoomFromDm(it, selectedUsers.value, createRoomFromDmAction)
                                } else {
                                    sendInvites(it, selectedUsers.value, sendInvitesAction)
                                }
                            }
                        }
                    }
                }
                is InvitePeopleEvent.CloseSearch -> {
                    searchActive = false
                    queryState.clearText()
                }
                is InvitePeopleEvent.ClearError -> {
                    sendInvitesAction.value = AsyncAction.Uninitialized
                    createRoomFromDmAction.value = AsyncAction.Uninitialized
                }
            }
        }

        return DefaultInvitePeopleState(
            room = room.map { },
            canInvite = selectedUsers.value.isNotEmpty() && !sendInvitesAction.value.isLoading(),
            selectedUsers = selectedUsers.value,
            searchQuery = queryState,
            isSearchActive = searchActive,
            searchResults = searchResults.value,
            showSearchLoader = showSearchLoader.value,
            sendInvitesAction = sendInvitesAction.value,
            createRoomFromDmAction = createRoomFromDmAction.value,
            suggestions = suggestions,
            eventSink = ::handleEvent,
        )
    }

    private fun CoroutineScope.sendInvites(
        room: JoinedRoom,
        selectedUsers: List<MatrixUser>,
        sendInvitesAction: MutableState<AsyncAction<Unit>>,
    ) = launch {
        sendInvitesAction.runUpdatingState {
            val failure = selectedUsers
                .map { room.inviteUserById(it.userId) }
                .firstNotNullOfOrNull { it.exceptionOrNull() }
            val invisibleFailure = failure?.let { invisibleChatFailure(it, room.info().isInvisible) }

            if (invisibleFailure != null) {
                appErrorStateService.showError(title = "Unable to invite", body = invisibleFailure)
            } else if (failure != null) {
                appErrorStateService.showError(
                    titleRes = CommonStrings.common_unable_to_invite_title,
                    bodyRes = CommonStrings.common_unable_to_invite_message,
                )
            }

            Result.success(Unit)
        }
    }

    private fun CoroutineScope.createRoomFromDm(
        currentRoom: JoinedRoom,
        selectedUsers: List<MatrixUser>,
        createRoomFromDmAction: MutableState<AsyncAction<RoomId>>,
    ) = launch {
        createRoomFromDmAction.runUpdatingState {
            val currentUsers = currentRoom.getMembers(limit = 100).getOrNull().orEmpty()
                .filter { it.membership.isActive() }
            val invitees = (currentUsers.map { it.userId } + selectedUsers.map { it.userId })
                .filter { it != matrixClient.sessionId }
                .distinct()
            matrixClient.createRoom(
                CreateRoomParameters(
                    name = null,
                    topic = null,
                    isEncrypted = true,
                    isDirect = false,
                    visibility = RoomVisibility.Private,
                    preset = RoomPreset.PRIVATE_CHAT,
                    invite = invitees,
                    avatar = null,
                    joinRuleOverride = JoinRule.Invite,
                    historyVisibilityOverride = RoomHistoryVisibility.Invited,
                    isSpace = false,
                )
            )
        }
    }

    @JvmName("toggleUserInSelectedUsers")
    private fun MutableState<ImmutableList<MatrixUser>>.toggleUser(user: MatrixUser) {
        value = if (value.containsUserId(user.userId)) {
            value.filterNot { it.userId == user.userId }
        } else {
            value + user
        }.toImmutableList()
    }

    /**
     * Replace the selected users with the more recent data (display name, avatar) found in [users], if any.
     */
    private fun MutableState<ImmutableList<MatrixUser>>.refreshWith(users: List<MatrixUser>) {
        val usersById = users.associateBy { it.userId }
        val refreshed = value.map { selectedUser -> usersById[selectedUser.userId] ?: selectedUser }
        if (refreshed != value) {
            value = refreshed.toImmutableList()
        }
    }

    private fun MutableState<SearchBarResultState<ImmutableList<InvitableUser>>>.updateSelection(selectedUsers: List<MatrixUser>) {
        val existingResults = value
        if (existingResults is SearchBarResultState.Results) {
            value = SearchBarResultState.Results(
                existingResults.results.map { iu ->
                    iu.copy(isSelected = selectedUsers.containsUserId(iu.matrixUser.userId))
                }.toImmutableList()
            )
        }
    }

    private fun List<MatrixUser>.containsUserId(userId: UserId): Boolean = any { it.userId == userId }

    private suspend fun performSearch(
        searchResults: MutableState<SearchBarResultState<ImmutableList<InvitableUser>>>,
        roomMembers: MutableState<AsyncData<ImmutableList<RoomMember>>>,
        selectedUsers: MutableState<ImmutableList<MatrixUser>>,
        showSearchLoader: MutableState<Boolean>,
        searchQuery: String,
    ) = withContext(coroutineDispatchers.io) {
        searchResults.value = SearchBarResultState.Initial
        showSearchLoader.value = false
        val joinedMembers = roomMembers.value.dataOrNull().orEmpty()

        userRepository.search(searchQuery).onEach { state ->
            showSearchLoader.value = state.isSearching
            // Keep the selected users up to date with the resolved profiles
            selectedUsers.refreshWith(state.results.filterNot { it.isUnresolved }.map { it.matrixUser })
            searchResults.value = when {
                state.results.isEmpty() && state.isSearching -> SearchBarResultState.Initial
                state.results.isEmpty() && !state.isSearching -> SearchBarResultState.NoResultsFound
                else -> SearchBarResultState.Results(state.results.map { result ->
                    val existingMembership = joinedMembers.firstOrNull { j -> j.userId == result.matrixUser.userId }?.membership
                    val isJoined = existingMembership == RoomMembershipState.JOIN
                    val isInvited = existingMembership == RoomMembershipState.INVITE
                    InvitableUser(
                        matrixUser = result.matrixUser,
                        isSelected = selectedUsers.value.containsUserId(result.matrixUser.userId),
                        isAlreadyJoined = isJoined,
                        isAlreadyInvited = isInvited,
                        isUnresolved = result.isUnresolved,
                    )
                }.toImmutableList())
            }
        }.launchIn(this)
    }

    private suspend fun fetchMembers(
        room: JoinedRoom,
        roomMembers: MutableState<AsyncData<ImmutableList<RoomMember>>>
    ) {
        suspend {
            room.filterMembers("", coroutineDispatchers.io).toImmutableList()
        }.runCatchingUpdatingState(roomMembers)
    }
}
