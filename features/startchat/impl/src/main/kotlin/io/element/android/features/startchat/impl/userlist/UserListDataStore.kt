/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.startchat.impl.userlist

import dev.zacsweers.metro.Inject
import io.element.android.libraries.matrix.api.user.MatrixUser
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

@Inject
class UserListDataStore {
    private val _selectedUsers: MutableStateFlow<List<MatrixUser>> = MutableStateFlow(emptyList())

    fun selectUser(user: MatrixUser) {
        _selectedUsers.update { selectedUsers ->
            if (selectedUsers.any { it.userId == user.userId }) {
                selectedUsers
            } else {
                selectedUsers + user
            }
        }
    }

    fun removeUserFromSelection(user: MatrixUser) {
        _selectedUsers.update { selectedUsers ->
            selectedUsers.filterNot { it.userId == user.userId }
        }
    }

    /**
     * Replace the selected users with the more recent data (display name, avatar) found in [users], if any.
     */
    fun refreshSelectedUsers(users: List<MatrixUser>) {
        val usersById = users.associateBy { it.userId }
        _selectedUsers.update { selectedUsers ->
            selectedUsers.map { selectedUser -> usersById[selectedUser.userId] ?: selectedUser }
        }
    }

    val selectedUsers = _selectedUsers.asStateFlow()
}
