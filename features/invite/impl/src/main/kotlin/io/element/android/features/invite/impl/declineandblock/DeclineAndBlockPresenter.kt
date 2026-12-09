/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.invite.impl.declineandblock

import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import io.element.android.features.invite.api.InviteData
import io.element.android.features.invite.impl.DeclineInvite
import io.element.android.libraries.architecture.AsyncAction
import io.element.android.libraries.architecture.Presenter
import io.element.android.libraries.designsystem.utils.snackbar.SnackbarDispatcher
import io.element.android.libraries.designsystem.utils.snackbar.SnackbarMessage
import io.element.android.libraries.ui.strings.CommonStrings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@AssistedInject
class DeclineAndBlockPresenter(
    @Assisted private val inviteData: InviteData,
    private val declineInvite: DeclineInvite,
    private val snackbarDispatcher: SnackbarDispatcher,
) : Presenter<DeclineAndBlockState> {
    @AssistedFactory
    fun interface Factory {
        fun create(inviteData: InviteData): DeclineAndBlockPresenter
    }

    @Composable
    override fun present(): DeclineAndBlockState {
        val reportReason = rememberTextFieldState()
        var blockUser by rememberSaveable { mutableStateOf(true) }
        var reportRoom by rememberSaveable { mutableStateOf(false) }
        val declineAction: MutableState<AsyncAction<Unit>> = remember { mutableStateOf(AsyncAction.Uninitialized) }

        val coroutineScope = rememberCoroutineScope()

        fun handleEvent(event: DeclineAndBlockEvent) {
            when (event) {
                DeclineAndBlockEvent.ClearDeclineAction -> declineAction.value = AsyncAction.Uninitialized
                DeclineAndBlockEvent.Decline -> coroutineScope.decline(reportReason.text.toString(), blockUser, reportRoom, declineAction)
                DeclineAndBlockEvent.ToggleBlockUser -> blockUser = !blockUser
                DeclineAndBlockEvent.ToggleReportRoom -> reportRoom = !reportRoom
            }
        }

        val hasReportReason = reportReason.text.isNotEmpty()
        return DeclineAndBlockState(
            reportRoom = reportRoom,
            reportReason = reportReason,
            blockUser = blockUser,
            declineAction = declineAction.value,
            canDecline = blockUser || reportRoom && hasReportReason,
            eventSink = ::handleEvent,
        )
    }

    private fun CoroutineScope.decline(
        reason: String,
        blockUser: Boolean,
        reportRoom: Boolean,
        action: MutableState<AsyncAction<Unit>>
    ) = launch {
        action.value = AsyncAction.Loading
        declineInvite(
            roomId = inviteData.roomId,
            blockUser = blockUser,
            reportRoom = reportRoom,
            reportReason = reason
        ).onSuccess {
            action.value = AsyncAction.Success(Unit)
        }.onFailure { error ->
            if (error is DeclineInvite.Exception.DeclineInviteFailed) {
                action.value = AsyncAction.Failure(error)
            } else {
                action.value = AsyncAction.Uninitialized
                snackbarDispatcher.post(SnackbarMessage(CommonStrings.error_unknown))
            }
        }
    }
}
