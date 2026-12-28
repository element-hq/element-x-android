/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.preferences.impl.notifications

import android.app.Activity
import android.media.RingtoneManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.progressSemantics
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import io.element.android.compound.theme.ElementTheme
import io.element.android.compound.tokens.generated.CompoundIcons
import io.element.android.features.preferences.impl.R
import io.element.android.libraries.androidutils.system.startNotificationSettingsIntent
import io.element.android.libraries.architecture.AsyncData
import io.element.android.libraries.architecture.coverage.ExcludeFromCoverage
import io.element.android.libraries.designsystem.components.Announcement
import io.element.android.libraries.designsystem.components.AnnouncementType
import io.element.android.libraries.designsystem.components.async.AsyncActionView
import io.element.android.libraries.designsystem.components.dialogs.ErrorDialog
import io.element.android.libraries.designsystem.components.dialogs.ListOption
import io.element.android.libraries.designsystem.components.dialogs.SingleSelectionDialog
import io.element.android.libraries.designsystem.components.list.ListItemContent
import io.element.android.libraries.designsystem.components.preferences.PreferenceCategory
import io.element.android.libraries.designsystem.components.preferences.PreferencePage
import io.element.android.libraries.designsystem.components.preferences.PreferenceSwitch
import io.element.android.libraries.designsystem.preview.ElementPreviewDark
import io.element.android.libraries.designsystem.preview.ElementPreviewLight
import io.element.android.libraries.designsystem.preview.PreviewWithHeight1280
import io.element.android.libraries.designsystem.theme.components.CircularProgressIndicator
import io.element.android.libraries.designsystem.theme.components.Icon
import io.element.android.libraries.designsystem.theme.components.IconButton
import io.element.android.libraries.designsystem.theme.components.IconSource
import io.element.android.libraries.designsystem.theme.components.ListItem
import io.element.android.libraries.designsystem.theme.components.Text
import io.element.android.libraries.designsystem.utils.OnLifecycleEvent
import io.element.android.libraries.fullscreenintent.api.FullScreenIntentPermissionsEvent
import io.element.android.libraries.matrix.api.room.RoomNotificationMode
import io.element.android.libraries.preferences.api.store.NotificationSound
import io.element.android.libraries.ui.strings.CommonStrings
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList

/**
 * A view that allows a user edit their global notification settings.
 * Ref: https://www.figma.com/design/pDlJZGBsri47FNTXMnEdXB/Compound-Android-Templates?node-id=4294-54110
 */
@Composable
fun NotificationSettingsView(
    state: NotificationSettingsState,
    onOpenEditDefault: (isOneToOne: Boolean) -> Unit,
    onTroubleshootNotificationsClick: () -> Unit,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    OnLifecycleEvent { _, event ->
        when (event) {
            Lifecycle.Event.ON_RESUME -> state.eventSink.invoke(NotificationSettingsEvent.RefreshSystemNotificationsEnabled)
            Lifecycle.Event.ON_CREATE,
            Lifecycle.Event.ON_START,
            Lifecycle.Event.ON_PAUSE,
            Lifecycle.Event.ON_STOP,
            Lifecycle.Event.ON_DESTROY,
            Lifecycle.Event.ON_ANY -> Unit
        }
    }
    PreferencePage(
        modifier = modifier,
        onBackClick = onBackClick,
        title = stringResource(id = R.string.screen_notification_settings_title)
    ) {
        when (state.matrixSettings) {
            is NotificationSettingsState.MatrixSettings.Invalid -> InvalidNotificationSettingsView(
                showError = state.matrixSettings.fixFailed,
                onContinueClick = { state.eventSink(NotificationSettingsEvent.FixConfigurationMismatch) },
                onDismissError = { state.eventSink(NotificationSettingsEvent.ClearConfigurationMismatchError) },
            )
            NotificationSettingsState.MatrixSettings.Uninitialized -> return@PreferencePage
            is NotificationSettingsState.MatrixSettings.Valid -> NotificationSettingsContentView(
                matrixSettings = state.matrixSettings,
                state = state,
                onNotificationsEnabledChange = { state.eventSink(NotificationSettingsEvent.SetNotificationsEnabled(it)) },
                onShowNotificationContentChange = { state.eventSink(NotificationSettingsEvent.SetShowNotificationContent(it)) },
                onGroupChatsClick = { onOpenEditDefault(false) },
                onDirectChatsClick = { onOpenEditDefault(true) },
                onMentionNotificationsChange = { state.eventSink(NotificationSettingsEvent.SetAtRoomNotificationsEnabled(it)) },
                // TODO We are removing the call notification toggle until support for call notifications has been added
                // onCallsNotificationsChanged = { state.eventSink(NotificationSettingsEvent.SetCallNotificationsEnabled(it)) },
                onInviteForMeNotificationsChange = { state.eventSink(NotificationSettingsEvent.SetInviteForMeNotificationsEnabled(it)) },
                onTroubleshootNotificationsClick = onTroubleshootNotificationsClick,
            )
        }
        AsyncActionView(
            async = state.changeNotificationSettingAction,
            errorMessage = { stringResource(R.string.screen_notification_settings_edit_failed_updating_default_mode) },
            onErrorDismiss = { state.eventSink(NotificationSettingsEvent.ClearNotificationChangeError) },
            onSuccess = {},
        )
    }
}

@Composable
private fun NotificationSettingsContentView(
    matrixSettings: NotificationSettingsState.MatrixSettings.Valid,
    state: NotificationSettingsState,
    onNotificationsEnabledChange: (Boolean) -> Unit,
    onShowNotificationContentChange: (Boolean) -> Unit,
    onGroupChatsClick: () -> Unit,
    onDirectChatsClick: () -> Unit,
    onMentionNotificationsChange: (Boolean) -> Unit,
    // TODO We are removing the call notification toggle until support for call notifications has been added
    // onCallsNotificationsChanged: (Boolean) -> Unit,
    onInviteForMeNotificationsChange: (Boolean) -> Unit,
    onTroubleshootNotificationsClick: () -> Unit,
) {
    val systemSettings: NotificationSettingsState.AppSettings = state.appSettings
    if (systemSettings.appNotificationsEnabled && !systemSettings.systemNotificationsEnabled) {
        SystemNotificationOffItem()
    }
    MainNotificationSwitch(
        appNotificationsEnabled = systemSettings.appNotificationsEnabled,
        onNotificationsEnabledChange = onNotificationsEnabledChange,
    )
    if (systemSettings.appNotificationsEnabled) {
        ShowNotificationContentSwitch(
            showNotificationContent = systemSettings.showNotificationContent,
            onShowNotificationContentChange = onShowNotificationContentChange,
        )
        if (!state.fullScreenIntentPermissionsState.permissionGranted) {
            FullScreenPermissionNotGrantedItem(
                onClick = {
                    state.fullScreenIntentPermissionsState.eventSink(FullScreenIntentPermissionsEvent.OpenSettings)
                }
            )
        }
        NotificationsCategory(
            matrixSettings = matrixSettings,
            onGroupChatsClick = onGroupChatsClick,
            onDirectChatsClick = onDirectChatsClick,
            onInviteForMeNotificationsChange = onInviteForMeNotificationsChange,
            onMentionNotificationsChange = onMentionNotificationsChange,
        )
        ActivityCategory(
            showAllActivityInRoomList = state.showAllActivityInRoomList,
            onShowAllActivityInRoomListChange = { newValue -> state.eventSink(NotificationSettingsEvent.ToggleShowAllActivityInRoomList(newValue)) },
        )
        SoundsPreferenceCategory(state = state)
        // TODO We are removing the call notification toggle until support for call notifications has been added
        // PreferenceSwitch(
        //     modifier = Modifier,
        //     title = stringResource(id = CommonStrings.screen_notification_settings_calls_label),
        //     isChecked = matrixSettings.callNotificationsEnabled,
        //     switchAlignment = Alignment.Top,
        //     onCheckedChange = onCallsNotificationsChanged
        // )
        TroubleshootCategory(onTroubleshootNotificationsClick = onTroubleshootNotificationsClick)
        if (state.showAdvancedSettings) {
            AdvancedSettingsCategory(state = state)
        }
    }
}

@Composable
private fun SystemNotificationOffItem() {
    val context = LocalContext.current
    ListItem(
        leadingContent = ListItemContent.Icon(IconSource.Vector(CompoundIcons.NotificationsOffSolid())),
        content = {
            Text(stringResource(id = R.string.screen_notification_settings_system_notifications_turned_off))
        },
        supportingContent = {
            Text(
                stringResource(
                    id = R.string.screen_notification_settings_system_notifications_action_required,
                    stringResource(id = R.string.screen_notification_settings_system_notifications_action_required_content_link)
                )
            )
        },
        onClick = {
            context.startNotificationSettingsIntent()
        }
    )
}

@Composable
private fun MainNotificationSwitch(
    appNotificationsEnabled: Boolean,
    onNotificationsEnabledChange: (Boolean) -> Unit
) {
    PreferenceSwitch(
        title = stringResource(id = R.string.screen_notification_settings_enable_notifications),
        isChecked = appNotificationsEnabled,
        onCheckedChange = onNotificationsEnabledChange,
    )
}

@Composable
private fun ShowNotificationContentSwitch(
    showNotificationContent: Boolean,
    onShowNotificationContentChange: (Boolean) -> Unit,
) {
    PreferenceSwitch(
        title = stringResource(id = R.string.screen_notification_settings_show_content_title_android),
        subtitle = stringResource(id = R.string.screen_notification_settings_show_content_subtitle_android),
        isChecked = showNotificationContent,
        onCheckedChange = onShowNotificationContentChange,
    )
}

@Composable
private fun FullScreenPermissionNotGrantedItem(
    onClick: () -> Unit,
) {
    PreferenceCategory {
        ListItem(
            leadingContent = ListItemContent.Icon(IconSource.Vector(CompoundIcons.VoiceCallSolid())),
            content = {
                Text(stringResource(id = R.string.full_screen_intent_banner_title_android))
            },
            supportingContent = {
                Text(stringResource(R.string.full_screen_intent_banner_message_android))
            },
            onClick = onClick,
        )
    }
}

@Composable
private fun NotificationsCategory(
    matrixSettings: NotificationSettingsState.MatrixSettings.Valid,
    onGroupChatsClick: () -> Unit,
    onDirectChatsClick: () -> Unit,
    onInviteForMeNotificationsChange: (Boolean) -> Unit,
    onMentionNotificationsChange: (Boolean) -> Unit,
) {
    PreferenceCategory(title = stringResource(id = R.string.screen_notification_settings_notification_section_title)) {
        ListItem(
            content = {
                Text(stringResource(id = R.string.screen_notification_settings_group_chats))
            },
            supportingContent = {
                Text(getTitleForRoomNotificationMode(mode = matrixSettings.defaultGroupNotificationMode))
            },
            onClick = onGroupChatsClick
        )
        ListItem(
            content = {
                Text(stringResource(id = R.string.screen_notification_settings_direct_chats))
            },
            supportingContent = {
                Text(getTitleForRoomNotificationMode(mode = matrixSettings.defaultOneToOneNotificationMode))
            },
            onClick = onDirectChatsClick
        )
        PreferenceSwitch(
            title = stringResource(id = R.string.screen_notification_settings_invite_for_me_label),
            isChecked = matrixSettings.inviteForMeNotificationsEnabled,
            onCheckedChange = onInviteForMeNotificationsChange
        )
        PreferenceSwitch(
            title = stringResource(id = R.string.screen_notification_settings_room_mention_label),
            isChecked = matrixSettings.atRoomNotificationsEnabled,
            onCheckedChange = onMentionNotificationsChange
        )
    }
}

@Composable
private fun ActivityCategory(
    showAllActivityInRoomList: Boolean,
    onShowAllActivityInRoomListChange: (Boolean) -> Unit,
) {
    PreferenceCategory(
        title = stringResource(id = R.string.screen_notification_settings_activity_section_title)
    ) {
        PreferenceSwitch(
            title = stringResource(R.string.screen_notification_settings_show_all_activity_title),
            subtitle = stringResource(R.string.screen_notification_settings_show_all_activity_subtitle),
            isChecked = showAllActivityInRoomList,
            onCheckedChange = onShowAllActivityInRoomListChange,
        )
    }
}

@Composable
private fun TroubleshootCategory(
    onTroubleshootNotificationsClick: () -> Unit,
) {
    PreferenceCategory(title = stringResource(id = R.string.troubleshoot_notifications_entry_point_section)) {
        ListItem(
            content = {
                Text(stringResource(id = R.string.troubleshoot_notifications_entry_point_title))
            },
            onClick = onTroubleshootNotificationsClick
        )
    }
}

@Composable
private fun AdvancedSettingsCategory(
    state: NotificationSettingsState,
) {
    PreferenceCategory(title = stringResource(id = CommonStrings.common_advanced_settings)) {
        ListItem(
            content = {
                Text(text = stringResource(id = R.string.screen_advanced_settings_push_provider_android))
            },
            trailingContent = when (state.currentPushDistributor) {
                AsyncData.Uninitialized,
                is AsyncData.Loading -> ListItemContent.Custom {
                    CircularProgressIndicator(
                        modifier = Modifier
                            .progressSemantics()
                            .size(20.dp),
                        strokeWidth = 2.dp
                    )
                }
                is AsyncData.Failure -> ListItemContent.Text(
                    stringResource(id = CommonStrings.common_error)
                )
                is AsyncData.Success -> ListItemContent.Text(
                    state.currentPushDistributor.dataOrNull()?.name.orEmpty()
                )
            },
            onClick = {
                if (state.currentPushDistributor.isReady()) {
                    state.eventSink(NotificationSettingsEvent.ChangePushProvider)
                }
            }
        )
    }
    if (state.showChangePushProviderDialog) {
        SingleSelectionDialog(
            title = stringResource(id = R.string.screen_advanced_settings_choose_distributor_dialog_title_android),
            options = state.availablePushDistributors.map { distributor ->
                // If there are several distributors with the same name, use the full name
                val title = if (state.availablePushDistributors.count { it.name == distributor.name } > 1) {
                    distributor.fullName
                } else {
                    distributor.name
                }
                ListOption(title = title)
            }.toImmutableList(),
            initialSelection = state.availablePushDistributors.indexOf(state.currentPushDistributor.dataOrNull()),
            onSelectOption = { index ->
                state.eventSink(
                    NotificationSettingsEvent.SetPushProvider(index)
                )
            },
            onDismissRequest = { state.eventSink(NotificationSettingsEvent.CancelChangePushProvider) },
        )
    }
}

@Composable
private fun SoundsPreferenceCategory(state: NotificationSettingsState) {
    PreferenceCategory(title = stringResource(id = R.string.screen_notification_settings_sound_section_title)) {
        val launchMessageSoundPicker = rememberSoundPickerOnClick(
            type = RingtoneManager.TYPE_NOTIFICATION,
            current = state.messageSound.sound,
            defaultUri = Settings.System.DEFAULT_NOTIFICATION_URI,
            onSoundPick = { sound -> state.eventSink(NotificationSettingsEvent.SetMessageSound(sound)) },
        )
        // Skip the initial 0 emission so the picker doesn't auto-open on screen entry; only
        // increments fired by LaunchMessageSoundPicker should launch it.
        LaunchedEffect(state.pendingMessageSoundPickerLaunch) {
            if (state.pendingMessageSoundPickerLaunch > 0) {
                launchMessageSoundPicker()
            }
        }
        ListItem(
            content = { Text(stringResource(id = R.string.screen_notification_settings_message_sound_label)) },
            supportingContent = { Text(state.messageSound.displayName) },
            onClick = { state.eventSink(NotificationSettingsEvent.ShowMessageSoundDialog) },
        )
        if (state.messageSound.copyError) {
            SoundCopyErrorRow(
                onDismissClick = { state.eventSink(NotificationSettingsEvent.DismissMessageSoundCopyError) },
            )
        }
        if (state.showMessageSoundDialog) {
            MessageSoundDialog(state)
        }

        val launchCallRingtonePicker = rememberSoundPickerOnClick(
            type = RingtoneManager.TYPE_RINGTONE,
            current = state.callRingtone.sound,
            defaultUri = Settings.System.DEFAULT_RINGTONE_URI,
            onSoundPick = { sound -> state.eventSink(NotificationSettingsEvent.SetCallRingtone(sound)) },
        )
        // Skip the initial 0 emission so the picker doesn't auto-open on screen entry; only
        // increments fired by LaunchCallRingtonePicker should launch it.
        LaunchedEffect(state.pendingCallRingtonePickerLaunch) {
            if (state.pendingCallRingtonePickerLaunch > 0) {
                launchCallRingtonePicker()
            }
        }
        ListItem(
            content = { Text(stringResource(id = R.string.screen_notification_settings_call_ringtone_label)) },
            supportingContent = { Text(state.callRingtone.displayName) },
            onClick = { state.eventSink(NotificationSettingsEvent.ShowCallRingtoneDialog) },
        )
        if (state.callRingtone.copyError) {
            SoundCopyErrorRow(
                onDismissClick = { state.eventSink(NotificationSettingsEvent.DismissCallRingtoneCopyError) },
            )
        }
        if (state.showCallRingtoneDialog) {
            CallRingtoneDialog(state)
        }
    }
}

@Composable
private fun MessageSoundDialog(state: NotificationSettingsState) {
    val initialSelection = when (state.messageSound.sound) {
        NotificationSound.ElementDefault -> 0
        NotificationSound.ElementFade -> 1
        NotificationSound.SystemDefault -> 2
        NotificationSound.Silent,
        is NotificationSound.Custom -> null
    }
    // When the user is on Custom or Silent, no preset row is selected — surface the current
    // sound as a subtitle so screen readers (and sighted users) still have state context.
    val subtitle = if (initialSelection == null) {
        stringResource(
            id = R.string.screen_notification_settings_message_sound_dialog_current_subtitle,
            state.messageSound.displayName,
        )
    } else {
        null
    }
    SingleSelectionDialog(
        title = stringResource(id = R.string.screen_notification_settings_message_sound_dialog_title),
        subtitle = subtitle,
        options = persistentListOf(
            ListOption(title = stringResource(id = R.string.screen_notification_settings_sound_element_default)),
            ListOption(title = stringResource(id = R.string.screen_notification_settings_sound_element_fade)),
            ListOption(title = stringResource(id = R.string.screen_notification_settings_sound_system_default)),
            ListOption(title = stringResource(id = R.string.screen_notification_settings_message_sound_dialog_choose_other)),
        ),
        initialSelection = initialSelection,
        onSelectOption = { index ->
            when (index) {
                0 -> state.eventSink(NotificationSettingsEvent.SelectMessageSoundPreset(NotificationSound.ElementDefault))
                1 -> state.eventSink(NotificationSettingsEvent.SelectMessageSoundPreset(NotificationSound.ElementFade))
                2 -> state.eventSink(NotificationSettingsEvent.SelectMessageSoundPreset(NotificationSound.SystemDefault))
                else -> state.eventSink(NotificationSettingsEvent.LaunchMessageSoundPicker)
            }
        },
        onDismissRequest = { state.eventSink(NotificationSettingsEvent.DismissMessageSoundDialog) },
    )
}

@Composable
private fun CallRingtoneDialog(state: NotificationSettingsState) {
    val initialSelection = when (state.callRingtone.sound) {
        NotificationSound.SystemDefault -> 0
        NotificationSound.ElementDefault,
        NotificationSound.ElementFade,
        NotificationSound.Silent,
        is NotificationSound.Custom -> null
    }
    val subtitle = if (initialSelection == null) {
        stringResource(
            id = R.string.screen_notification_settings_message_sound_dialog_current_subtitle,
            state.callRingtone.displayName,
        )
    } else {
        null
    }
    SingleSelectionDialog(
        title = stringResource(id = R.string.screen_notification_settings_call_ringtone_label),
        subtitle = subtitle,
        options = persistentListOf(
            ListOption(title = stringResource(id = R.string.screen_notification_settings_sound_system_default)),
            ListOption(title = stringResource(id = R.string.screen_notification_settings_message_sound_dialog_choose_other)),
        ),
        initialSelection = initialSelection,
        onSelectOption = { index ->
            when (index) {
                0 -> state.eventSink(NotificationSettingsEvent.SelectCallRingtonePreset(NotificationSound.SystemDefault))
                else -> state.eventSink(NotificationSettingsEvent.LaunchCallRingtonePicker)
            }
        },
        onDismissRequest = { state.eventSink(NotificationSettingsEvent.DismissCallRingtoneDialog) },
    )
}

@Composable
private fun SoundCopyErrorRow(
    onDismissClick: () -> Unit,
) {
    ListItem(
        modifier = Modifier
            .background(ElementTheme.colors.bgSubtleSecondary)
            .semantics { liveRegion = LiveRegionMode.Polite },
        content = {
            Text(
                text = stringResource(R.string.screen_notification_settings_sound_set_sound_error_title),
                style = ElementTheme.typography.fontBodyMdRegular,
                color = ElementTheme.colors.textSecondary,
            )
        },
        trailingContent = ListItemContent.Custom { _ ->
            IconButton(onClick = onDismissClick) {
                Icon(
                    imageVector = CompoundIcons.Close(),
                    contentDescription = stringResource(R.string.screen_notification_settings_sound_set_sound_error_dismiss_a11y),
                )
            }
        },
    )
}

@Composable
private fun rememberSoundPickerOnClick(
    type: Int,
    current: NotificationSound,
    defaultUri: Uri,
    onSoundPick: (NotificationSound) -> Unit,
): () -> Unit {
    // Paparazzi previews don't provide a LocalActivityResultRegistryOwner, which
    // rememberLauncherForActivityResult requires. Skip the launcher in inspection mode and
    // return a no-op click handler — previews don't need to launch the picker.
    if (LocalInspectionMode.current) return {}
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val sound = result.data?.toPickedNotificationSound(defaultUri)
            if (sound != null) {
                onSoundPick(sound)
            }
        }
    }
    return {
        launcher.launch(buildRingtonePickerIntent(type = type, current = current, defaultUri = defaultUri))
    }
}

@Composable
@ReadOnlyComposable
private fun getTitleForRoomNotificationMode(mode: RoomNotificationMode?) =
    when (mode) {
        RoomNotificationMode.ALL_MESSAGES -> stringResource(id = R.string.screen_notification_settings_edit_mode_all_messages)
        RoomNotificationMode.MENTIONS_AND_KEYWORDS_ONLY -> stringResource(id = R.string.screen_notification_settings_edit_mode_mentions_and_keywords)
        RoomNotificationMode.MUTE -> stringResource(id = CommonStrings.common_mute)
        null -> ""
    }

@Composable
private fun InvalidNotificationSettingsView(
    showError: Boolean,
    onContinueClick: () -> Unit,
    onDismissError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Announcement(
        title = stringResource(R.string.screen_notification_settings_configuration_mismatch),
        description = stringResource(R.string.screen_notification_settings_configuration_mismatch_description),
        type = AnnouncementType.Actionable(
            onActionClick = onContinueClick,
            actionText = stringResource(CommonStrings.action_continue),
            onDismissClick = null,
        ),
        modifier = modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )

    if (showError) {
        ErrorDialog(
            title = stringResource(id = CommonStrings.dialog_title_error),
            content = stringResource(id = R.string.screen_notification_settings_failed_fixing_configuration),
            onSubmit = onDismissError
        )
    }
}

@PreviewWithHeight1280
@Composable
internal fun NotificationSettingsViewLightPreview(
    @PreviewParameter(NotificationSettingsStatePreviewParam::class) state: NotificationSettingsState
) = ElementPreviewLight { ContentToPreview(state) }

@PreviewWithHeight1280
@Composable
internal fun NotificationSettingsViewDarkPreview(
    @PreviewParameter(NotificationSettingsStatePreviewParam::class) state: NotificationSettingsState
) = ElementPreviewDark { ContentToPreview(state) }

@ExcludeFromCoverage
@Composable
private fun ContentToPreview(state: NotificationSettingsState) {
    NotificationSettingsView(
        state = state,
        onBackClick = {},
        onOpenEditDefault = {},
        onTroubleshootNotificationsClick = {},
    )
}
