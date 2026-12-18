/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.timeline.components.receipt.bottomsheet

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.unit.dp
import io.element.android.compound.theme.ElementTheme
import io.element.android.compound.tokens.generated.CompoundIcons
import io.element.android.libraries.core.direct.DirectRoute
import io.element.android.libraries.designsystem.components.list.ListItemContent
import io.element.android.libraries.designsystem.theme.components.IconSource
import io.element.android.libraries.designsystem.components.avatar.AvatarSize
import io.element.android.libraries.designsystem.preview.ElementPreview
import io.element.android.libraries.designsystem.preview.PreviewsDayNight
import io.element.android.libraries.designsystem.theme.components.ListItem
import io.element.android.libraries.designsystem.theme.components.ModalBottomSheet
import io.element.android.libraries.designsystem.theme.components.Text
import io.element.android.libraries.matrix.api.core.UserId
import io.element.android.libraries.matrix.api.user.MatrixUser
import io.element.android.libraries.matrix.ui.components.MatrixUserRow
import io.element.android.libraries.matrix.ui.messages.ProvideRoomMemberProfiles
import io.element.android.libraries.matrix.ui.messages.rememberRoomMember
import io.element.android.libraries.previewutils.room.aRoomMemberList
import io.element.android.libraries.ui.strings.CommonStrings
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReadReceiptBottomSheet(
    state: ReadReceiptBottomSheetState,
    onUserDataClick: (UserId) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isVisible = state.selectedEvent != null

    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
    )
    val coroutineScope = rememberCoroutineScope()
    if (isVisible) {
        ModalBottomSheet(
            modifier = modifier,
//            modifier = modifier.navigationBarsPadding() - FIXME after https://issuetracker.google.com/issues/275849044
//                    .imePadding()
            sheetState = sheetState,
            onDismissRequest = {
                coroutineScope.launch {
                    sheetState.hide()
                    state.eventSink(ReadReceiptBottomSheetEvent.Dismiss)
                }
            },
            scrollable = false,
        ) {
            ReadReceiptBottomSheetContent(
                state = state,
                onUserDataClick = {
                    coroutineScope.launch {
                        sheetState.hide()
                        state.eventSink(ReadReceiptBottomSheetEvent.Dismiss)
                        onUserDataClick.invoke(it)
                    }
                },
            )
            // FIXME remove after https://issuetracker.google.com/issues/275849044
            Spacer(modifier = Modifier.height(32.dp))
        }
    }
}

@Composable
private fun ReadReceiptBottomSheetContent(
    state: ReadReceiptBottomSheetState,
    onUserDataClick: (UserId) -> Unit,
) {
    val receipts = state.selectedEvent?.readReceiptState?.receipts.orEmpty()
    // Where a message of ours in an invisible chat has got to (read when the sheet opens).
    val delivery = state.selectedEvent?.eventId?.let { DirectRoute.delivery(it.value) }
    LazyColumn {
        if (delivery != null) {
            val nobody = delivery.direct.isEmpty() && delivery.server.isEmpty() && delivery.relayed.isEmpty()
            item { ListItem(content = { Text(text = if (nobody) "Not delivered to anyone yet" else "Delivered to") }) }
            items(items = delivery.direct) { DeliveryUserRow(userId = UserId(it), how = "Directly", onUserDataClick = onUserDataClick) }
            items(items = delivery.relayed) {
                DeliveryUserRow(userId = UserId(it), how = "Via another member", onUserDataClick = onUserDataClick)
            }
            if (delivery.server.isNotEmpty()) {
                item {
                    ListItem(
                        leadingContent = ListItemContent.Icon(IconSource.Vector(CompoundIcons.Host())),
                        supportingContent = { Text(text = "Server, for " + delivery.server.joinToString()) },
                        content = { Text(text = DirectRoute.serverName) },
                    )
                }
            }
        }
        if (delivery == null || receipts.isNotEmpty()) {
            item {
                ListItem(
                    content = {
                        Text(text = stringResource(id = CommonStrings.common_seen_by))
                    }
                )
            }
        }
        items(
            items = receipts
        ) {
            val member = rememberRoomMember(it.userId)
            MatrixUserRow(
                modifier = Modifier.clickable { onUserDataClick(it.userId) },
                matrixUser = MatrixUser(
                    userId = it.userId,
                    displayName = member?.displayName,
                    avatarUrl = member?.avatarUrl,
                ),
                avatarSize = AvatarSize.ReadReceiptList,
                trailingContent = {
                    Text(
                        text = it.formattedDate,
                        style = ElementTheme.typography.fontBodySmRegular,
                        color = ElementTheme.colors.textSecondary,
                    )
                }
            )
        }
    }
}

@Composable
private fun DeliveryUserRow(userId: UserId, how: String, onUserDataClick: (UserId) -> Unit) {
    val member = rememberRoomMember(userId)
    MatrixUserRow(
        modifier = Modifier.clickable { onUserDataClick(userId) },
        matrixUser = MatrixUser(userId = userId, displayName = member?.displayName, avatarUrl = member?.avatarUrl),
        avatarSize = AvatarSize.ReadReceiptList,
        trailingContent = {
            Text(text = how, style = ElementTheme.typography.fontBodySmRegular, color = ElementTheme.colors.textSecondary)
        }
    )
}

@PreviewsDayNight
@Composable
internal fun ReadReceiptBottomSheetPreview(@PreviewParameter(ReadReceiptBottomSheetStatePreviewParam::class) state: ReadReceiptBottomSheetState) {
    ElementPreview(fillMaxSize = true) {
        ProvideRoomMemberProfiles(members = aRoomMemberList()) {
            ReadReceiptBottomSheet(
                state = state,
                onUserDataClick = {},
            )
        }
    }
}
