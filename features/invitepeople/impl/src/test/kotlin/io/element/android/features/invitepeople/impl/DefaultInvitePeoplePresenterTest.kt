/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.invitepeople.impl

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import app.cash.turbine.ReceiveTurbine
import com.google.common.truth.Truth.assertThat
import io.element.android.features.invitepeople.api.InvitePeopleEvent
import io.element.android.libraries.architecture.AsyncData
import io.element.android.libraries.core.coroutine.CoroutineDispatchers
import io.element.android.libraries.designsystem.theme.components.SearchBarResultState
import io.element.android.libraries.matrix.api.MatrixClient
import io.element.android.libraries.matrix.api.core.RoomId
import io.element.android.libraries.matrix.api.core.UserId
import io.element.android.libraries.matrix.api.encryption.identity.IdentityState
import io.element.android.libraries.matrix.api.room.CurrentUserMembership
import io.element.android.libraries.matrix.api.room.JoinedRoom
import io.element.android.libraries.matrix.api.room.RoomMembersState
import io.element.android.libraries.matrix.api.room.RoomMembershipState
import io.element.android.libraries.matrix.api.user.MatrixUser
import io.element.android.libraries.matrix.test.AN_EXCEPTION
import io.element.android.libraries.matrix.test.A_ROOM_ID
import io.element.android.libraries.matrix.test.A_USER_ID
import io.element.android.libraries.matrix.test.A_USER_ID_2
import io.element.android.libraries.matrix.test.FakeMatrixClient
import io.element.android.libraries.matrix.test.encryption.FakeEncryptionService
import io.element.android.libraries.matrix.test.room.FakeBaseRoom
import io.element.android.libraries.matrix.test.room.FakeJoinedRoom
import io.element.android.libraries.matrix.test.room.aRoomInfo
import io.element.android.libraries.matrix.test.room.aRoomMember
import io.element.android.libraries.matrix.test.room.aRoomMemberList
import io.element.android.libraries.matrix.ui.components.aMatrixUser
import io.element.android.libraries.matrix.ui.components.aMatrixUserList
import io.element.android.libraries.ui.strings.CommonStrings
import io.element.android.libraries.usersearch.api.UserRepository
import io.element.android.libraries.usersearch.api.UserSearchResult
import io.element.android.libraries.usersearch.api.UserSearchResultState
import io.element.android.libraries.usersearch.test.FakeUserRepository
import io.element.android.services.apperror.api.AppErrorStateService
import io.element.android.services.apperror.test.FakeAppErrorStateService
import io.element.android.tests.testutils.WarmUpRule
import io.element.android.tests.testutils.awaitLastSequentialItem
import io.element.android.tests.testutils.lambda.lambdaError
import io.element.android.tests.testutils.lambda.lambdaRecorder
import io.element.android.tests.testutils.lambda.value
import io.element.android.tests.testutils.test
import io.element.android.tests.testutils.testCoroutineDispatchers
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test

internal class DefaultInvitePeoplePresenterTest {
    @get:Rule
    val warmUpRule = WarmUpRule()

    @Test
    fun `present - initial state has no results and no search`() = runTest {
        val presenter = createDefaultInvitePeoplePresenter()
        presenter.test {
            val initialState = awaitItemAsDefault()
            assertThat(initialState.room).isEqualTo(AsyncData.Success(Unit))
            assertThat(initialState.searchResults).isInstanceOf(SearchBarResultState.Initial::class.java)
            assertThat(initialState.isSearchActive).isFalse()
            assertThat(initialState.canInvite).isFalse()
            assertThat(initialState.searchQuery.text.toString()).isEmpty()

            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `present - updates search active state`() = runTest {
        val presenter = createDefaultInvitePeoplePresenter(
            coroutineDispatchers = testCoroutineDispatchers(useUnconfinedTestDispatcher = true)
        )
        presenter.test {
            val initialState = awaitItem()
            skipItems(1)

            initialState.eventSink(DefaultInvitePeopleEvent.OnSearchActiveChanged(true))

            val resultState = awaitItemAsDefault()
            assertThat(resultState.isSearchActive).isTrue()
            resultState.searchQuery.setTextAndPlaceCursorAtEnd("some query")
            assertThat(awaitItemAsDefault().searchQuery.text.toString()).isEqualTo("some query")
            resultState.eventSink(InvitePeopleEvent.CloseSearch)
            skipItems(1)
            awaitItemAsDefault().also {
                assertThat(it.isSearchActive).isFalse()
                assertThat(it.searchQuery.text.toString()).isEmpty()
            }
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `present - performs search and handles empty result list`() = runTest {
        val repository = FakeUserRepository()
        val presenter = createDefaultInvitePeoplePresenter(
            userRepository = repository,
            coroutineDispatchers = testCoroutineDispatchers(useUnconfinedTestDispatcher = true)
        )
        presenter.test {
            val initialState = awaitItemAsDefault()
            initialState.searchQuery.setTextAndPlaceCursorAtEnd("some query")
            assertThat(repository.providedQuery).isEqualTo("some query")
            repository.emitState(UserSearchResultState(results = emptyList(), isSearching = true))
            skipItems(2)
            awaitItemAsDefault().also { state ->
                assertThat(state.searchResults).isInstanceOf(SearchBarResultState.Initial::class.java)
                assertThat(state.showSearchLoader).isTrue()
            }
            repository.emitState(results = emptyList(), isSearching = false)
            awaitItemAsDefault().also { state ->
                assertThat(state.searchResults).isInstanceOf(SearchBarResultState.NoResultsFound::class.java)
                assertThat(state.showSearchLoader).isFalse()
            }
        }
    }

    @Test
    fun `present - performs search and handles user results`() = runTest {
        val repository = FakeUserRepository()
        val presenter = createDefaultInvitePeoplePresenter(
            userRepository = repository,
            coroutineDispatchers = testCoroutineDispatchers(useUnconfinedTestDispatcher = true)
        )
        presenter.test {
            val initialState = awaitItemAsDefault()
            skipItems(1)

            initialState.searchQuery.setTextAndPlaceCursorAtEnd("some query")
            skipItems(1)

            assertThat(repository.providedQuery).isEqualTo("some query")
            repository.emitStateWithUsers(users = aMatrixUserList())

            val resultState = awaitItemAsDefault()
            assertThat(resultState.searchResults).isInstanceOf(SearchBarResultState.Results::class.java)

            val expectedUsers = aMatrixUserList()
            val users = resultState.searchResults.users()
            expectedUsers.forEachIndexed { index, matrixUser ->
                assertThat(users[index].matrixUser).isEqualTo(matrixUser)
                // All users are joined or invited
                if (users[index].isAlreadyInvited) {
                    assertThat(users[index].isAlreadyJoined).isFalse()
                } else {
                    assertThat(users[index].isAlreadyJoined).isTrue()
                }
                assertThat(users[index].isSelected).isFalse()
            }
        }
    }

    @Test
    fun `present - performs search and handles membership state of existing users`() = runTest {
        val userList = aMatrixUserList()
        val joinedUser = userList[0]
        val invitedUser = userList[1]

        val repository = FakeUserRepository()
        val coroutineDispatchers = testCoroutineDispatchers(useUnconfinedTestDispatcher = true)
        val presenter = createDefaultInvitePeoplePresenter(
            userRepository = repository,
            roomMembersState = RoomMembersState.Ready(
                persistentListOf(
                    aRoomMember(
                        userId = joinedUser.userId,
                        membership = RoomMembershipState.JOIN
                    ),
                    aRoomMember(
                        userId = invitedUser.userId,
                        membership = RoomMembershipState.INVITE
                    ),
                )
            ),
            coroutineDispatchers = coroutineDispatchers,
        )
        presenter.test {
            val initialState = awaitItemAsDefault()
            skipItems(1)

            initialState.searchQuery.setTextAndPlaceCursorAtEnd("some query")
            skipItems(1)

            assertThat(repository.providedQuery).isEqualTo("some query")
            repository.emitStateWithUsers(users = aMatrixUserList())

            val resultState = awaitItemAsDefault()
            assertThat(resultState.searchResults).isInstanceOf(SearchBarResultState.Results::class.java)

            val users = resultState.searchResults.users()

            // The result that matches a user with JOINED membership is marked as such
            val userWhoShouldBeJoined = users.find { it.matrixUser == joinedUser }
            assertThat(userWhoShouldBeJoined).isNotNull()
            assertThat(userWhoShouldBeJoined?.isAlreadyJoined).isTrue()
            assertThat(userWhoShouldBeJoined?.isAlreadyInvited).isFalse()

            // The result that matches a user with INVITED membership is marked as such
            val userWhoShouldBeInvited = users.find { it.matrixUser == invitedUser }
            assertThat(userWhoShouldBeInvited).isNotNull()
            assertThat(userWhoShouldBeInvited?.isAlreadyJoined).isFalse()
            assertThat(userWhoShouldBeInvited?.isAlreadyInvited).isTrue()

            // All other users are neither joined nor invited
            val otherUsers = users.minus(userWhoShouldBeInvited!!).minus(userWhoShouldBeJoined!!)
            assertThat(otherUsers.none { it.isAlreadyInvited }).isTrue()
            assertThat(otherUsers.none { it.isAlreadyJoined }).isTrue()
        }
    }

    @Test
    fun `present - performs search and handles unresolved results`() = runTest {
        val userList = aMatrixUserList()
        val joinedUser = userList[0]
        val invitedUser = userList[1]

        val repository = FakeUserRepository()
        val presenter = createDefaultInvitePeoplePresenter(
            userRepository = repository,
            roomMembersState =
                RoomMembersState.Ready(
                    persistentListOf(
                        aRoomMember(
                            userId = joinedUser.userId,
                            membership = RoomMembershipState.JOIN
                        ),
                        aRoomMember(
                            userId = invitedUser.userId,
                            membership = RoomMembershipState.INVITE
                        ),
                    )
                ),
            coroutineDispatchers = testCoroutineDispatchers(useUnconfinedTestDispatcher = true)
        )

        presenter.test {
            val initialState = awaitItemAsDefault()
            skipItems(1)

            initialState.searchQuery.setTextAndPlaceCursorAtEnd("some query")
            skipItems(1)

            assertThat(repository.providedQuery).isEqualTo("some query")

            val unresolvedUser =
                UserSearchResult(aMatrixUser(id = A_USER_ID.value), isUnresolved = true)
            repository.emitState(listOf(unresolvedUser) + aMatrixUserList().map {
                UserSearchResult(
                    it
                )
            })

            val resultState = awaitItemAsDefault()
            assertThat(resultState.searchResults).isInstanceOf(SearchBarResultState.Results::class.java)

            val users = resultState.searchResults.users()

            val userWhoShouldBeUnresolved = users.first()
            assertThat(userWhoShouldBeUnresolved.isUnresolved).isTrue()

            // All other users are neither joined nor invited
            val otherUsers = users.minus(userWhoShouldBeUnresolved)
            assertThat(otherUsers.none { it.isUnresolved }).isTrue()
        }
    }

    @Test
    fun `present - toggle users updates selected user state`() = runTest {
        val repository = FakeUserRepository()
        val presenter = createDefaultInvitePeoplePresenter(
            userRepository = repository,
            coroutineDispatchers = testCoroutineDispatchers(useUnconfinedTestDispatcher = true)
        )
        presenter.test {
            val initialState = awaitItem()
            skipItems(1)

            // When we toggle a user not in the list, they are added
            initialState.eventSink(DefaultInvitePeopleEvent.ToggleUser(aMatrixUser()))
            assertThat(awaitItemAsDefault().selectedUsers).containsExactly(aMatrixUser())

            // Toggling a different user also adds them
            initialState.eventSink(DefaultInvitePeopleEvent.ToggleUser(aMatrixUser(id = A_USER_ID_2.value)))
            assertThat(awaitItemAsDefault().selectedUsers).containsExactly(
                aMatrixUser(),
                aMatrixUser(id = A_USER_ID_2.value)
            )

            // Toggling the first user removes them
            initialState.eventSink(DefaultInvitePeopleEvent.ToggleUser(aMatrixUser()))
            assertThat(awaitItemAsDefault().selectedUsers).containsExactly(aMatrixUser(id = A_USER_ID_2.value))
        }
    }

    @Test
    fun `present - selected users appear as such in search results`() = runTest {
        val repository = FakeUserRepository()
        val presenter = createDefaultInvitePeoplePresenter(
            userRepository = repository,
            coroutineDispatchers = testCoroutineDispatchers(useUnconfinedTestDispatcher = true)
        )
        presenter.test {
            val initialState = awaitItemAsDefault()
            skipItems(1)

            val selectedUser = aMatrixUser(displayName = "John Doe")

            initialState.eventSink(DefaultInvitePeopleEvent.ToggleUser(selectedUser))

            initialState.searchQuery.setTextAndPlaceCursorAtEnd("some query")
            skipItems(1)

            assertThat(repository.providedQuery).isEqualTo("some query")
            repository.emitStateWithUsers(users = aMatrixUserList() + selectedUser)
            skipItems(1)

            val resultState = awaitItemAsDefault()
            assertThat(resultState.searchResults).isInstanceOf(SearchBarResultState.Results::class.java)

            val users = resultState.searchResults.users()

            // The one user we have previously toggled is marked as selected
            val shouldBeSelectedUser = users.find { it.matrixUser == selectedUser }
            assertThat(shouldBeSelectedUser).isNotNull()
            assertThat(shouldBeSelectedUser?.isSelected).isTrue()

            // And no others are
            val allOtherUsers = users.minus(shouldBeSelectedUser!!)
            assertThat(allOtherUsers.none { it.isSelected }).isTrue()
        }
    }

    @Test
    fun `present - toggling a user updates existing search results`() = runTest {
        val repository = FakeUserRepository()
        val presenter = createDefaultInvitePeoplePresenter(
            userRepository = repository,
            coroutineDispatchers = testCoroutineDispatchers(useUnconfinedTestDispatcher = true)
        )
        presenter.test {
            val initialState = awaitItemAsDefault()
            skipItems(1)

            val selectedUser = aMatrixUser(displayName = "John Doe")

            // Given a query is made
            initialState.searchQuery.setTextAndPlaceCursorAtEnd("some query")
            skipItems(1)

            assertThat(repository.providedQuery).isEqualTo("some query")
            repository.emitStateWithUsers(users = aMatrixUserList() + selectedUser)
            awaitItemAsDefault().also { state ->
                // selectedUser is not selected
                assertThat(state.searchResults).isInstanceOf(SearchBarResultState.Results::class.java)
                val users = state.searchResults.users()
                val shouldNotBeSelectedUser = users.find { it.matrixUser == selectedUser }
                assertThat(shouldNotBeSelectedUser).isNotNull()
                assertThat(shouldNotBeSelectedUser?.isSelected).isFalse()
            }

            // And then a user is toggled
            initialState.eventSink(DefaultInvitePeopleEvent.ToggleUser(selectedUser))
            skipItems(1)
            val resultState = awaitItemAsDefault()

            // The results are updated...
            assertThat(resultState.searchResults).isInstanceOf(SearchBarResultState.Results::class.java)
            val users = resultState.searchResults.users()

            // The one user we have now toggled is marked as selected
            val shouldBeSelectedUser = users.find { it.matrixUser == selectedUser }
            assertThat(shouldBeSelectedUser).isNotNull()
            assertThat(shouldBeSelectedUser?.isSelected).isTrue()

            // And no others are
            val allOtherUsers = users.minus(shouldBeSelectedUser!!)
            assertThat(allOtherUsers.none { it.isSelected }).isTrue()
        }
    }

    @Test
    fun `present - selecting a user before their profile is resolved keeps the selection consistent`() = runTest {
        val repository = FakeUserRepository()
        val presenter = createDefaultInvitePeoplePresenter(
            userRepository = repository,
            coroutineDispatchers = testCoroutineDispatchers(useUnconfinedTestDispatcher = true)
        )
        presenter.test {
            val initialState = awaitItemAsDefault()
            skipItems(1)
            val unresolvedUser = aMatrixUser(id = A_USER_ID.value, displayName = null, avatarUrl = null)
            val resolvedUser = aMatrixUser(id = A_USER_ID.value, displayName = "John Doe", avatarUrl = "mxc://avatar")

            initialState.searchQuery.setTextAndPlaceCursorAtEnd(A_USER_ID.value)
            repository.emitState(results = listOf(UserSearchResult(unresolvedUser, isUnresolved = true)), isSearching = true)
            // The user is selected before their profile is resolved
            initialState.eventSink(DefaultInvitePeopleEvent.ToggleUser(unresolvedUser))
            expectMostRecentItemAsDefault().also { state ->
                assertThat(state.selectedUsers).containsExactly(unresolvedUser)
                assertThat(state.searchResults.users().single().isSelected).isTrue()
            }

            // The profile is resolved
            repository.emitStateWithUsers(users = listOf(resolvedUser))
            expectMostRecentItemAsDefault().also { state ->
                // The selected user is updated with the resolved profile, and is still selected in the search results
                assertThat(state.selectedUsers).containsExactly(resolvedUser)
                assertThat(state.searchResults.users().single().matrixUser).isEqualTo(resolvedUser)
                assertThat(state.searchResults.users().single().isSelected).isTrue()
                assertThat(state.canInvite).isTrue()
            }

            // Unselecting the resolved user clears the selection
            initialState.eventSink(DefaultInvitePeopleEvent.ToggleUser(resolvedUser))
            expectMostRecentItemAsDefault().also { state ->
                assertThat(state.selectedUsers).isEmpty()
                assertThat(state.searchResults.users().single().isSelected).isFalse()
                assertThat(state.canInvite).isFalse()
            }
        }
    }

    @Test
    fun `present - a selected user whose profile changed is still selected in search results`() = runTest {
        val repository = FakeUserRepository()
        val presenter = createDefaultInvitePeoplePresenter(
            userRepository = repository,
            coroutineDispatchers = testCoroutineDispatchers(useUnconfinedTestDispatcher = true)
        )
        presenter.test {
            val initialState = awaitItemAsDefault()
            skipItems(1)
            val selectedUser = aMatrixUser(id = A_USER_ID.value, displayName = "Old name")
            val updatedUser = aMatrixUser(id = A_USER_ID.value, displayName = "New name")
            initialState.eventSink(DefaultInvitePeopleEvent.ToggleUser(selectedUser))

            initialState.searchQuery.setTextAndPlaceCursorAtEnd("some query")
            repository.emitStateWithUsers(users = listOf(updatedUser))
            expectMostRecentItemAsDefault().also { state ->
                assertThat(state.selectedUsers).containsExactly(updatedUser)
                assertThat(state.searchResults.users().single().isSelected).isTrue()
            }
        }
    }

    @Test
    fun `present - toggling a selected user with different profile data unselects them`() = runTest {
        val repository = FakeUserRepository()
        val presenter = createDefaultInvitePeoplePresenter(
            userRepository = repository,
            coroutineDispatchers = testCoroutineDispatchers(useUnconfinedTestDispatcher = true)
        )
        presenter.test {
            val initialState = awaitItemAsDefault()
            skipItems(1)
            initialState.eventSink(DefaultInvitePeopleEvent.ToggleUser(aMatrixUser(id = A_USER_ID.value, displayName = null)))
            assertThat(awaitItemAsDefault().selectedUsers).hasSize(1)
            initialState.eventSink(DefaultInvitePeopleEvent.ToggleUser(aMatrixUser(id = A_USER_ID.value, displayName = "John Doe")))
            assertThat(awaitItemAsDefault().selectedUsers).isEmpty()
        }
    }

    @Test
    fun `present - toggling a user and send invite success`() = runTest {
        val repository = FakeUserRepository()
        val inviteUserResult = lambdaRecorder<UserId, Result<Unit>> { userId: UserId ->
            Result.success(Unit)
        }
        val encryptionService = FakeEncryptionService(
            getUserIdentityResult = { _ -> Result.success(null) },
        )
        val presenter = createDefaultInvitePeoplePresenter(
            userRepository = repository,
            inviteUserResult = inviteUserResult,
            coroutineDispatchers = testCoroutineDispatchers(useUnconfinedTestDispatcher = true),
            matrixClient = FakeMatrixClient(encryptionService = encryptionService),
        )
        presenter.test {
            val initialState = awaitItem()
            skipItems(1)
            val selectedUser = aMatrixUser()
            repository.emitStateWithUsers(users = aMatrixUserList() + selectedUser)
            skipItems(1)
            // And then a user is toggled
            initialState.eventSink(DefaultInvitePeopleEvent.ToggleUser(selectedUser))
            skipItems(1)
            val resultState = awaitItemAsDefault()
            // The results are updated...
            assertThat(resultState.searchResults).isInstanceOf(SearchBarResultState.Results::class.java)
            // Send invites
            initialState.eventSink(InvitePeopleEvent.SendInvites)

            // Can't invite in the loading state
            awaitItem().run {
                assertThat(sendInvitesAction.isLoading()).isTrue()
                assertThat(canInvite).isFalse()
            }

            delay(1_000)
            inviteUserResult.assertions().isCalledOnce().with(
                value(selectedUser.userId)
            )

            // Can invite again once the action is finished
            awaitItem().run {
                assertThat(sendInvitesAction.isReady()).isTrue()
                assertThat(canInvite).isTrue()
            }
        }
    }

    @Test
    fun `present - toggling a user and send invite error`() = runTest {
        val repository = FakeUserRepository()
        val inviteUserResult = lambdaRecorder<UserId, Result<Unit>> { _: UserId ->
            Result.failure(AN_EXCEPTION)
        }
        val showErrorResResult = lambdaRecorder<Int, Int, Unit> { _, _ -> }

        val encryptionService = FakeEncryptionService(
            getUserIdentityResult = { _ -> Result.success(null) },
        )
        val presenter = createDefaultInvitePeoplePresenter(
            userRepository = repository,
            inviteUserResult = inviteUserResult,
            coroutineDispatchers = testCoroutineDispatchers(useUnconfinedTestDispatcher = true),
            appErrorStateService = FakeAppErrorStateService(
                showErrorResResult = showErrorResResult,
            ),
            matrixClient = FakeMatrixClient(encryptionService = encryptionService),
        )
        presenter.test {
            val initialState = awaitItem()
            skipItems(1)
            val selectedUser = aMatrixUser()
            repository.emitStateWithUsers(users = aMatrixUserList() + selectedUser)
            skipItems(1)
            // And then a user is toggled
            initialState.eventSink(DefaultInvitePeopleEvent.ToggleUser(selectedUser))
            skipItems(1)
            val resultState = awaitItemAsDefault()
            // The results are updated...
            assertThat(resultState.searchResults).isInstanceOf(SearchBarResultState.Results::class.java)
            // Send invites
            initialState.eventSink(InvitePeopleEvent.SendInvites)

            // Can't invite in the loading state
            awaitItem().run {
                assertThat(sendInvitesAction.isLoading()).isTrue()
                assertThat(canInvite).isFalse()
            }

            delay(1_000)
            inviteUserResult.assertions().isCalledOnce().with(
                value(selectedUser.userId)
            )
            showErrorResResult.assertions()
                .isCalledOnce()
                .with(
                    value(CommonStrings.common_unable_to_invite_title),
                    value(CommonStrings.common_unable_to_invite_message)
                )

            // Can invite again once the action is finished
            awaitItem().run {
                assertThat(sendInvitesAction.isReady()).isTrue()
                assertThat(canInvite).isTrue()
            }
        }
    }

    @Test
    fun `present - when joinedRoom is not provided, it is retrieved on the MatrixClient`() = runTest {
        val matrixClient = FakeMatrixClient().apply {
            givenGetRoomResult(A_ROOM_ID, FakeJoinedRoom())
        }
        val presenter = createDefaultInvitePeoplePresenter(
            joinedRoom = null,
            roomId = A_ROOM_ID,
            matrixClient = matrixClient,
        )
        presenter.test {
            val initialState = awaitItemAsDefault()
            assertThat(initialState.room.isLoading()).isTrue()
            val finalState = awaitItemAsDefault()
            assertThat(finalState.room).isEqualTo(AsyncData.Success(Unit))
        }
    }

    @Test
    fun `present - when joinedRoom is not provided, it is retrieved on the MatrixClient - error case`() = runTest {
        val matrixClient = FakeMatrixClient()
        val presenter = createDefaultInvitePeoplePresenter(
            joinedRoom = null,
            roomId = A_ROOM_ID,
            matrixClient = matrixClient,
        )
        presenter.test {
            val initialState = awaitItemAsDefault()
            assertThat(initialState.room.isLoading()).isTrue()
            val finalState = awaitItemAsDefault()
            assertThat(finalState.room.errorOrNull()?.message).isEqualTo("Room not found")
        }
    }

    @Test
    fun `present - suggestions are loaded from recent DM rooms`() = runTest {
        val dmRoomId = RoomId("!dm_room:server.org")
        val otherUserId = UserId("@frank:server.org")
        val matrixClient = FakeMatrixClient(sessionId = A_USER_ID).apply {
            // Track the DM room as recently visited
            trackRecentlyVisitedRoom(dmRoomId)
            // Set up a DM room with the other user
            givenGetRoomResult(
                dmRoomId,
                FakeBaseRoom(
                    sessionId = A_USER_ID,
                    roomId = dmRoomId,
                    initialRoomInfo = aRoomInfo(
                        id = dmRoomId,
                        isDm = true,
                        activeMembersCount = 2,
                        currentUserMembership = CurrentUserMembership.JOINED,
                    ),
                    getDirectRoomMemberResult = { aRoomMember(userId = otherUserId, displayName = "Frank") }
                )
            )
        }
        val presenter = createDefaultInvitePeoplePresenter(
            matrixClient = matrixClient,
            // Use empty room members so the suggestion doesn't get filtered
            roomMembersState = RoomMembersState.Ready(persistentListOf()),
            coroutineDispatchers = testCoroutineDispatchers(useUnconfinedTestDispatcher = true),
        )
        presenter.test {
            skipItems(2)
            val state = awaitItemAsDefault()
            assertThat(state.suggestions).hasSize(1)
            assertThat(state.suggestions.first().matrixUser.userId).isEqualTo(otherUserId)
            assertThat(state.suggestions.first().isSelected).isFalse()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `present - suggestions filters out existing room members`() = runTest {
        val dmRoomId = RoomId("!dm_room:server.org")
        val alreadyJoinedUserId = UserId("@frank:server.org")
        val matrixClient = FakeMatrixClient(sessionId = A_USER_ID).apply {
            trackRecentlyVisitedRoom(dmRoomId)
            givenGetRoomResult(
                dmRoomId,
                FakeBaseRoom(
                    sessionId = A_USER_ID,
                    roomId = dmRoomId,
                    initialRoomInfo = aRoomInfo(
                        id = dmRoomId,
                        isDm = true,
                        activeMembersCount = 2,
                        currentUserMembership = CurrentUserMembership.JOINED,
                    ),
                    getDirectRoomMemberResult = { aRoomMember(userId = alreadyJoinedUserId, displayName = "Frank") }
                )
            )
        }
        // The user in the suggestion is already a member of the target room
        val presenter = createDefaultInvitePeoplePresenter(
            matrixClient = matrixClient,
            roomMembersState = RoomMembersState.Ready(
                persistentListOf(
                    aRoomMember(userId = alreadyJoinedUserId, membership = RoomMembershipState.JOIN)
                )
            ),
            coroutineDispatchers = testCoroutineDispatchers(useUnconfinedTestDispatcher = true),
        )
        presenter.test {
            skipItems(1)
            // The suggestion should be filtered out because the user is already a room member
            val state = awaitItemAsDefault()
            assertThat(state.suggestions).isEmpty()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `present - users are prompted for confirmation if they attempt to invite unknown users`() = runTest {
        val alice = aMatrixUser("@alice:example.com")
        val bob = aMatrixUser("@bob:example.com")
        val charlie = aMatrixUser("@charlie:example.com")

        val getUserIdentityResult = lambdaRecorder<UserId, Result<IdentityState?>> { userId ->
            when (userId.value) {
                alice.userId.value -> Result.success(IdentityState.Pinned)
                bob.userId.value -> Result.success(null)
                else -> Result.failure(AN_EXCEPTION)
            }
        }

        val inviteUserResult = lambdaRecorder<UserId, Result<Unit>> { userId: UserId ->
            Result.success(Unit)
        }
        val encryptionService = FakeEncryptionService(
            getUserIdentityResult = getUserIdentityResult
        )

        val presenter = createDefaultInvitePeoplePresenter(
            coroutineDispatchers = testCoroutineDispatchers(useUnconfinedTestDispatcher = true),
            inviteUserResult = inviteUserResult,
            matrixClient = FakeMatrixClient(encryptionService = encryptionService),
        )
        presenter.test {
            val initialState = awaitItem()
            skipItems(1)

            // When we toggle a user not in the list, they are added, and we fetch their identity.
            initialState.eventSink(DefaultInvitePeopleEvent.ToggleUser(alice))
            delay(100)
            awaitItemAsDefault().eventSink(DefaultInvitePeopleEvent.ToggleUser(bob))
            delay(100)
            awaitItemAsDefault().eventSink(DefaultInvitePeopleEvent.ToggleUser(charlie))
            delay(100)

            // If we do not have their identity cached, or fail to fetch it, we should mark them as unknown.
            awaitItemAsDefault().run {
                assertThat(selectedUsers).containsExactly(alice, bob, charlie)
                eventSink(InvitePeopleEvent.SendInvites)
            }

            getUserIdentityResult.assertions().isCalledExactly(3).withSequence(
                listOf(value(alice.userId)),
                listOf(value(bob.userId)),
                listOf(value(charlie.userId))
            )

            // When we then try to invite these users, we should prompt for confirmation first.
            awaitItemAsDefault().run {
                assertThat(sendInvitesAction).isInstanceOf(ConfirmingUnknownUserInvitation::class.java)
                assertThat(canInvite).isTrue()
                eventSink(InvitePeopleEvent.SendInvites)
            }

            delay(1_000)
            inviteUserResult.assertions().isCalledExactly(3).withSequence(
                listOf(value(alice.userId)),
                listOf(value(bob.userId)),
                listOf(value(charlie.userId))
            )

            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `present - selecting remove on confirmation prompt unselects unknown users`() = runTest {
        val alice = aMatrixUser("@alice:example.com")
        val bob = aMatrixUser("@bob:example.com")
        val charlie = aMatrixUser("@charlie:example.com")

        val repository = FakeUserRepository()

        val getUserIdentityResult = lambdaRecorder<UserId, Result<IdentityState?>> { userId ->
            when (userId.value) {
                alice.userId.value -> Result.success(IdentityState.Pinned)
                bob.userId.value -> Result.success(null)
                else -> Result.failure(AN_EXCEPTION)
            }
        }

        val encryptionService = FakeEncryptionService(
            getUserIdentityResult = getUserIdentityResult
        )

        val presenter = createDefaultInvitePeoplePresenter(
            userRepository = repository,
            coroutineDispatchers = testCoroutineDispatchers(useUnconfinedTestDispatcher = true),
            matrixClient = FakeMatrixClient(encryptionService = encryptionService),
        )
        presenter.test {
            val initialState = awaitItemAsDefault()
            skipItems(1)

            // When we toggle a user not in the list, they are added, and we fetch their identity.
            initialState.eventSink(DefaultInvitePeopleEvent.ToggleUser(alice))
            delay(100)
            awaitItemAsDefault().eventSink(DefaultInvitePeopleEvent.ToggleUser(bob))
            delay(100)
            awaitItemAsDefault().eventSink(DefaultInvitePeopleEvent.ToggleUser(charlie))
            delay(100)

            // And the search is matching Alice and Bob
            initialState.searchQuery.setTextAndPlaceCursorAtEnd("some query")
            assertThat(repository.providedQuery).isEqualTo("some query")
            repository.emitState(
                UserSearchResultState(
                    results = listOf(UserSearchResult(alice), UserSearchResult(bob)),
                    isSearching = true
                )
            )
            skipItems(2)

            awaitItemAsDefault().run {
                assertThat(selectedUsers).containsExactly(alice, bob, charlie)

                // Both Alice and Bob are selected in searchResults
                assertThat(
                    searchResults.users().map { Pair(it.matrixUser, it.isSelected) }
                ).containsExactly(Pair(alice, true), Pair(bob, true))

                eventSink(InvitePeopleEvent.SendInvites)
            }

            getUserIdentityResult.assertions().isCalledExactly(3).withSequence(
                listOf(value(alice.userId)),
                listOf(value(bob.userId)),
                listOf(value(charlie.userId))
            )

            // When we then try to invite these user, we should prompt for confirmation first.
            awaitItemAsDefault().run {
                assertThat(sendInvitesAction).isInstanceOf(ConfirmingUnknownUserInvitation::class.java)
                assertThat(canInvite).isTrue()
                eventSink(DefaultInvitePeopleEvent.RemoveUnknownUsers)
            }

            // Selecting "remove" should remove all unknown users, but keeps those who are known.
            (awaitLastSequentialItem() as DefaultInvitePeopleState).run {
                assertThat(sendInvitesAction.isUninitialized()).isTrue()
                assertThat(selectedUsers).containsExactly(alice)

                // Bob is no longer selected in searchResults
                assertThat(
                    searchResults.users().map { Pair(it.matrixUser, it.isSelected) }
                ).containsExactly(Pair(alice, true), Pair(bob, false))
            }
        }
    }

    @Test
    fun `present - dismissing confirmation prompt does not affect selection`() = runTest {
        val alice = aMatrixUser("@alice:example.com")
        val bob = aMatrixUser("@bob:example.com")
        val charlie = aMatrixUser("@charlie:example.com")

        val getUserIdentityResult = lambdaRecorder<UserId, Result<IdentityState?>> { userId ->
            when (userId.value) {
                alice.userId.value -> Result.success(IdentityState.Pinned)
                bob.userId.value -> Result.success(null)
                else -> Result.failure(AN_EXCEPTION)
            }
        }

        val encryptionService = FakeEncryptionService(
            getUserIdentityResult = getUserIdentityResult
        )

        val presenter = createDefaultInvitePeoplePresenter(
            coroutineDispatchers = testCoroutineDispatchers(useUnconfinedTestDispatcher = true),
            matrixClient = FakeMatrixClient(encryptionService = encryptionService),
        )
        presenter.test {
            val initialState = awaitItem()
            skipItems(1)

            // When we toggle a user not in the list, they are added, and we fetch their identity.
            initialState.eventSink(DefaultInvitePeopleEvent.ToggleUser(alice))
            delay(100)
            awaitItemAsDefault().eventSink(DefaultInvitePeopleEvent.ToggleUser(bob))
            delay(100)
            awaitItemAsDefault().eventSink(DefaultInvitePeopleEvent.ToggleUser(charlie))
            delay(100)

            awaitItemAsDefault().run {
                assertThat(selectedUsers).containsExactly(alice, bob, charlie)
                eventSink(InvitePeopleEvent.SendInvites)
            }

            getUserIdentityResult.assertions().isCalledExactly(3).withSequence(
                listOf(value(alice.userId)),
                listOf(value(bob.userId)),
                listOf(value(charlie.userId))
            )

            // When we then try to invite these user, we should prompt for confirmation first.
            awaitItemAsDefault().run {
                assertThat(sendInvitesAction).isInstanceOf(ConfirmingUnknownUserInvitation::class.java)
                assertThat(canInvite).isTrue()
                eventSink(DefaultInvitePeopleEvent.DismissUnknownUsersModal)
            }

            // Dismissing should not modify the selection at all
            (awaitLastSequentialItem() as DefaultInvitePeopleState).run {
                assertThat(sendInvitesAction.isUninitialized()).isTrue()
                assertThat(selectedUsers).containsExactly(alice, bob, charlie)
            }
        }
    }

    @Test
    fun `present - inviting someone to a DM creates a new room`() = runTest {
        val alice = aMatrixUser("@alice:example.com")

        val matrixClient = FakeMatrixClient(
            encryptionService = FakeEncryptionService(
                getUserIdentityResult = lambdaRecorder { userId: UserId ->
                    Result.success(IdentityState.Pinned)
                }
            )
        )
        val presenter = createDefaultInvitePeoplePresenter(
            coroutineDispatchers = testCoroutineDispatchers(useUnconfinedTestDispatcher = true),
            matrixClient = matrixClient,
            joinedRoom = FakeJoinedRoom(
                baseRoom = FakeBaseRoom(
                    initialRoomInfo = aRoomInfo(isDm = true),
                    getMembersResult = { Result.success(listOf(aRoomMember(userId = alice.userId, membership = RoomMembershipState.JOIN))) },
                )
            )
        )
        presenter.test {
            val initialState = awaitItem()
            skipItems(1)

            // We want to add a new user to a DM
            initialState.eventSink(DefaultInvitePeopleEvent.ToggleUser(alice))

            // And we send the invites
            initialState.eventSink(InvitePeopleEvent.SendInvites)

            skipItems(1)

            awaitItemAsDefault().run {
                assertThat(canInvite).isTrue()
                assertThat(sendInvitesAction.isUninitialized()).isTrue()
                // Inviting to a DM should trigger the creation of a new room
                assertThat(createRoomFromDmAction.isLoading()).isTrue()
            }

            awaitItemAsDefault().run {
                assertThat(sendInvitesAction.isUninitialized()).isTrue()
                // Once the room is created, the action should be successful
                assertThat(createRoomFromDmAction.isSuccess()).isTrue()
            }
        }
    }

    private suspend fun FakeUserRepository.emitStateWithUsers(
        users: List<MatrixUser>,
        isSearching: Boolean = false
    ) {
        emitState(
            results = users.map { UserSearchResult(it) },
            isSearching = isSearching,
        )
    }

    private suspend fun FakeUserRepository.emitState(
        results: List<UserSearchResult>,
        isSearching: Boolean = false
    ) {
        val state = UserSearchResultState(
            results = results,
            isSearching = isSearching
        )
        emitState(state)
    }

    private fun SearchBarResultState<ImmutableList<InvitableUser>>.users() =
        (this as? SearchBarResultState.Results<ImmutableList<InvitableUser>>)?.results.orEmpty()
}

private suspend fun <T> ReceiveTurbine<T>.awaitItemAsDefault(): DefaultInvitePeopleState {
    return awaitItem() as DefaultInvitePeopleState
}

private fun <T> ReceiveTurbine<T>.expectMostRecentItemAsDefault(): DefaultInvitePeopleState {
    return expectMostRecentItem() as DefaultInvitePeopleState
}

fun TestScope.createDefaultInvitePeoplePresenter(
    roomMembersState: RoomMembersState = RoomMembersState.Ready(aRoomMemberList()),
    inviteUserResult: (UserId) -> Result<Unit> = { lambdaError() },
    joinedRoom: JoinedRoom? = FakeJoinedRoom(
        inviteUserResult = inviteUserResult,
    ).apply {
        givenRoomMembersState(roomMembersState)
    },
    roomId: RoomId = A_ROOM_ID,
    userRepository: UserRepository = FakeUserRepository(),
    coroutineDispatchers: CoroutineDispatchers = testCoroutineDispatchers(),
    appErrorStateService: AppErrorStateService = FakeAppErrorStateService(),
    matrixClient: MatrixClient = FakeMatrixClient(),
): DefaultInvitePeoplePresenter {
    return DefaultInvitePeoplePresenter(
        joinedRoom = joinedRoom,
        roomId = roomId,
        userRepository = userRepository,
        coroutineDispatchers = coroutineDispatchers,
        sessionCoroutineScope = backgroundScope,
        appErrorStateService = appErrorStateService,
        matrixClient = matrixClient,
    )
}
