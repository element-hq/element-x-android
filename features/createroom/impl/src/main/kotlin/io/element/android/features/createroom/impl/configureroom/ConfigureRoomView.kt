/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.createroom.impl.configureroom

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.vectorResource
import io.element.android.libraries.designsystem.utils.CommonDrawables
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.unit.dp
import io.element.android.compound.theme.ElementTheme
import io.element.android.compound.tokens.generated.CompoundIcons
import io.element.android.features.createroom.impl.R
import io.element.android.libraries.architecture.coverage.ExcludeFromCoverage
import io.element.android.libraries.core.direct.INVISIBLE_CHAT_WARNING
import io.element.android.libraries.core.direct.invisibleChatFailure
import io.element.android.libraries.designsystem.atomic.atoms.RoundedIconAtom
import io.element.android.libraries.designsystem.atomic.atoms.RoundedIconAtomSize
import io.element.android.libraries.designsystem.components.async.AsyncActionView
import io.element.android.libraries.designsystem.components.async.AsyncActionViewDefaults
import io.element.android.libraries.designsystem.components.avatar.AvatarData
import io.element.android.libraries.designsystem.components.avatar.AvatarSize
import io.element.android.libraries.designsystem.components.avatar.AvatarType
import io.element.android.libraries.designsystem.components.button.BackButton
import io.element.android.libraries.designsystem.components.form.LowercaseInputTransformation
import io.element.android.libraries.designsystem.components.list.ListItemContent
import io.element.android.libraries.designsystem.modifiers.clearFocusOnTap
import io.element.android.libraries.designsystem.preview.ElementPreviewDark
import io.element.android.libraries.designsystem.preview.ElementPreviewLight
import io.element.android.libraries.designsystem.preview.PreviewWithLargeHeight
import io.element.android.libraries.designsystem.theme.components.ListItem
import io.element.android.libraries.designsystem.theme.components.ListSectionHeader
import io.element.android.libraries.designsystem.theme.components.Scaffold
import io.element.android.libraries.designsystem.theme.components.Text
import io.element.android.libraries.designsystem.theme.components.TextButton
import io.element.android.libraries.designsystem.theme.components.TextField
import io.element.android.libraries.designsystem.theme.components.TopAppBar
import io.element.android.libraries.matrix.api.core.RoomId
import io.element.android.libraries.matrix.api.spaces.SpaceRoom
import io.element.android.libraries.matrix.ui.components.AvatarActionBottomSheet
import io.element.android.libraries.matrix.ui.components.AvatarPickerState
import io.element.android.libraries.matrix.ui.components.AvatarPickerView
import io.element.android.libraries.matrix.ui.room.address.RoomAddressField
import io.element.android.libraries.permissions.api.PermissionsView
import io.element.android.libraries.ui.strings.CommonStrings
import kotlinx.collections.immutable.ImmutableList

@Composable
fun ConfigureRoomView(
    state: ConfigureRoomState,
    onBackClick: () -> Unit,
    onCreateRoomSuccess: (RoomId) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isSpace = state.isSpace
    val focusManager = LocalFocusManager.current
    val isAvatarActionsSheetVisible = remember { mutableStateOf(false) }

    fun onAvatarClick() {
        focusManager.clearFocus()
        isAvatarActionsSheetVisible.value = true
    }

    Scaffold(
        modifier = modifier.clearFocusOnTap(focusManager),
        topBar = {
            ConfigureRoomToolbar(
                isSpace = isSpace,
                isNextActionEnabled = state.isValid,
                onBackClick = onBackClick,
                onNextClick = {
                    focusManager.clearFocus()
                    state.eventSink(ConfigureRoomEvent.CreateRoom)
                },
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .consumeWindowInsets(padding),
        ) {
            RoomNameWithAvatar(
                isSpace = isSpace,
                modifier = Modifier.padding(horizontal = 16.dp),
                avatarUri = state.config.avatarUri,
                roomName = state.roomName,
                onAvatarClick = ::onAvatarClick,
            )
            Spacer(modifier = Modifier.height(16.dp))
            if (!state.isSpace) {
                RoomTypeOptions(
                    isInvisible = state.config.isInvisible,
                    onSelect = { state.eventSink(ConfigureRoomEvent.SetInvisible(it)) },
                )
            }
            if (state.config.isInvisible) {
                Text(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    text = INVISIBLE_CHAT_WARNING,
                    style = ElementTheme.typography.fontBodySmRegular,
                    color = ElementTheme.colors.textCriticalPrimary,
                )
                return@Column
            }
            RoomTopic(
                modifier = Modifier.padding(horizontal = 16.dp),
                topic = state.topic,
            )
            Spacer(modifier = Modifier.height(16.dp))
            if (!state.isSpace && state.spaces.isNotEmpty()) {
                SelectParentSpaceOptions(
                    spaces = state.spaces,
                    selectedSpace = state.config.parentSpace,
                    onSelectSpace = { state.eventSink(ConfigureRoomEvent.SetParentSpace(it)) },
                )
            }
            RoomJoinRuleOptions(
                options = state.availableJoinRules,
                selected = state.config.visibilityState.joinRuleItem,
                parentSpace = state.config.parentSpace,
                onOptionClick = {
                    focusManager.clearFocus()
                    state.eventSink(ConfigureRoomEvent.JoinRuleChanged(it))
                },
            )
            if (state.config.visibilityState !is RoomVisibilityState.Private) {
                ListSectionHeader(title = stringResource(R.string.screen_create_room_room_address_section_title))
                RoomAddressField(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    state = state.roomAddress,
                    homeserverName = state.homeserverName,
                    addressValidity = state.roomAddressValidity,
                    label = null,
                    supportingText = stringResource(R.string.screen_create_room_room_address_section_footer),
                    inputTransformation = LowercaseInputTransformation,
                )
            }
        }
    }

    AvatarActionBottomSheet(
        actions = state.avatarActions,
        isVisible = isAvatarActionsSheetVisible.value,
        onDismiss = { isAvatarActionsSheetVisible.value = false },
        onSelectAction = { state.eventSink(ConfigureRoomEvent.HandleAvatarAction(it)) }
    )

    AsyncActionView(
        async = state.createRoomAction,
        progressDialog = {
            AsyncActionViewDefaults.ProgressDialog(
                progressText = stringResource(if (isSpace) CommonStrings.common_creating_space else CommonStrings.common_creating_room),
            )
        },
        onSuccess = { onCreateRoomSuccess(it) },
        errorMessage = { error ->
            invisibleChatFailure(error, state.config.isInvisible)
                ?: stringResource(if (isSpace) R.string.screen_create_room_error_creating_space else R.string.screen_create_room_error_creating_room)
        },
        onRetry = { state.eventSink(ConfigureRoomEvent.CreateRoom) },
        onErrorDismiss = { state.eventSink(ConfigureRoomEvent.CancelCreateRoom) },
    )

    PermissionsView(
        state = state.cameraPermissionState,
    )
}

@Composable
private fun ConfigureRoomToolbar(
    isSpace: Boolean,
    isNextActionEnabled: Boolean,
    onBackClick: () -> Unit,
    onNextClick: () -> Unit,
) {
    TopAppBar(
        titleStr = stringResource(if (isSpace) R.string.screen_create_room_new_space_title else R.string.screen_create_room_new_room_title),
        navigationIcon = { BackButton(onClick = onBackClick) },
        actions = {
            TextButton(
                text = stringResource(CommonStrings.action_create),
                enabled = isNextActionEnabled,
                onClick = onNextClick,
            )
        }
    )
}

@Composable
private fun RoomNameWithAvatar(
    isSpace: Boolean,
    avatarUri: String?,
    roomName: TextFieldState,
    onAvatarClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .padding(end = 8.dp)
                .size(AvatarSize.EditRoomDetails.dp),
            contentAlignment = Alignment.Center,
        ) {
            val avatarState = remember(avatarUri) {
                if (avatarUri != null) {
                    AvatarPickerState.Selected(
                        avatarData = AvatarData(id = "#", name = null, url = avatarUri, size = AvatarSize.EditRoomDetails),
                        type = if (isSpace) AvatarType.Space() else AvatarType.Room(),
                    )
                } else {
                    val containerSize = 48.dp
                    val padding = PaddingValues((AvatarSize.EditRoomDetails.dp - containerSize) / 2)
                    AvatarPickerState.Pick(buttonSize = 48.dp, iconSize = 24.dp, externalPadding = padding)
                }
            }
            AvatarPickerView(
                state = avatarState,
                onClick = onAvatarClick,
            )
        }

        TextField(
            modifier = Modifier.padding(bottom = 18.dp),
            label = stringResource(CommonStrings.common_name),
            state = roomName,
            placeholder = stringResource(R.string.screen_create_room_name_placeholder),
            lineLimits = TextFieldLineLimits.SingleLine,
        )
    }
}

@Composable
private fun RoomTopic(
    topic: TextFieldState,
    modifier: Modifier = Modifier,
) {
    TextField(
        modifier = modifier,
        label = stringResource(R.string.screen_create_room_topic_label),
        state = topic,
        lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 3),
        placeholder = stringResource(R.string.screen_create_room_topic_placeholder),
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Sentences,
        ),
    )
}

@Composable
internal fun ConfigureRoomOptions(
    title: String,
    modifier: Modifier = Modifier,
    hasDivider: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier.selectableGroup()
    ) {
        ListSectionHeader(title = title, hasDivider = hasDivider)
        content()
    }
}

@Composable
private fun RoomTypeOptions(
    isInvisible: Boolean,
    onSelect: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    ConfigureRoomOptions(
        title = "Room type",
        modifier = modifier,
    ) {
        listOf(false, true).forEach { invisible ->
            val isSelected = invisible == isInvisible
            ListItem(
                leadingContent = ListItemContent.Custom {
                    RoundedIconAtom(
                        size = RoundedIconAtomSize.Big,
                        imageVector = if (invisible) ImageVector.vectorResource(CommonDrawables.ic_invisible) else CompoundIcons.Chat(),
                        tint = if (isSelected) ElementTheme.colors.iconPrimary else ElementTheme.colors.iconSecondary,
                        backgroundTint = Color.Transparent,
                    )
                },
                content = { Text(text = if (invisible) "Invisible chats (Hadron)" else "Standard") },
                supportingContent = {
                    Text(
                        text = if (invisible) {
                            "Kept only on its members' devices. No server sees the room, or who is in it."
                        } else {
                            "A room on your homeserver."
                        }
                    )
                },
                trailingContent = ListItemContent.RadioButton(selected = isSelected),
                onClick = { onSelect(invisible) },
            )
        }
    }
}

@Composable
private fun RoomJoinRuleOptions(
    options: ImmutableList<JoinRuleItem>,
    selected: JoinRuleItem,
    onOptionClick: (JoinRuleItem) -> Unit,
    parentSpace: SpaceRoom?,
    modifier: Modifier = Modifier,
) {
    ConfigureRoomOptions(
        title = stringResource(R.string.screen_create_room_room_access_section_title),
        modifier = modifier,
    ) {
        options.forEach { item ->
            val isSelected = item == selected
            ListItem(
                leadingContent = ListItemContent.Custom {
                    RoundedIconAtom(
                        size = RoundedIconAtomSize.Big,
                        imageVector = when (item) {
                            JoinRuleItem.PublicVisibility.Public -> CompoundIcons.Public()
                            is JoinRuleItem.PrivateVisibility.Restricted -> CompoundIcons.Space()
                            JoinRuleItem.PublicVisibility.AskToJoin,
                            is JoinRuleItem.PrivateVisibility.AskToJoinRestricted -> CompoundIcons.UserAdd()
                            JoinRuleItem.PrivateVisibility.Private -> CompoundIcons.Lock()
                        },
                        tint = if (isSelected) ElementTheme.colors.iconPrimary else ElementTheme.colors.iconSecondary,
                        backgroundTint = Color.Transparent,
                    )
                },
                content = {
                    val title = when (item) {
                        JoinRuleItem.PublicVisibility.Public -> stringResource(R.string.screen_create_room_room_access_section_public_option_title)
                        is JoinRuleItem.PrivateVisibility.Restricted -> stringResource(R.string.screen_create_room_room_access_section_restricted_option_title)
                        JoinRuleItem.PublicVisibility.AskToJoin -> stringResource(R.string.screen_create_room_room_access_section_knocking_option_title)
                        is JoinRuleItem.PrivateVisibility.AskToJoinRestricted -> stringResource(
                            R.string.screen_create_room_room_access_section_knocking_restricted_option_title
                        )
                        JoinRuleItem.PrivateVisibility.Private -> stringResource(R.string.screen_create_room_room_access_section_private_option_title)
                    }
                    Text(text = title)
                },
                supportingContent = {
                    val description = when (item) {
                        JoinRuleItem.PublicVisibility.Public -> stringResource(R.string.screen_create_room_room_access_section_public_option_description)
                        is JoinRuleItem.PrivateVisibility.Restricted -> stringResource(
                            R.string.screen_create_room_room_access_section_restricted_option_description,
                            parentSpace?.displayName.orEmpty()
                        )
                        JoinRuleItem.PublicVisibility.AskToJoin -> stringResource(R.string.screen_create_room_room_access_section_knocking_option_description)
                        is JoinRuleItem.PrivateVisibility.AskToJoinRestricted -> stringResource(
                            R.string.screen_create_room_room_access_section_knocking_restricted_option_description,
                            parentSpace?.displayName.orEmpty()
                        )
                        JoinRuleItem.PrivateVisibility.Private -> stringResource(R.string.screen_create_room_room_access_section_private_option_description)
                    }
                    Text(text = description)
                },
                trailingContent = ListItemContent.RadioButton(selected = isSelected),
                onClick = { onOptionClick(item) },
            )
        }
    }
}

@PreviewWithLargeHeight
@Composable
internal fun ConfigureRoomViewLightPreview(@PreviewParameter(ConfigureRoomStatePreviewParam::class) state: ConfigureRoomState) =
    ElementPreviewLight { ContentToPreview(state) }

@PreviewWithLargeHeight
@Composable
internal fun ConfigureRoomViewDarkPreview(@PreviewParameter(ConfigureRoomStatePreviewParam::class) state: ConfigureRoomState) =
    ElementPreviewDark { ContentToPreview(state) }

@ExcludeFromCoverage
@Composable
private fun ContentToPreview(state: ConfigureRoomState) {
    ConfigureRoomView(
        state = state,
        onBackClick = {},
        onCreateRoomSuccess = {},
    )
}
