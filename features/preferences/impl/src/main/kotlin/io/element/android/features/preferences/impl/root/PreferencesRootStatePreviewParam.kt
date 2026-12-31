/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.preferences.impl.root

import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import io.element.android.appconfig.AuthenticationConfig
import io.element.android.features.preferences.impl.account.PreferencesAccountState
import io.element.android.features.preferences.impl.account.aPreferencesAccountState
import io.element.android.features.preferences.impl.userstatus.UserStatusPickerState
import io.element.android.features.preferences.impl.userstatus.UserStatusState
import io.element.android.features.preferences.impl.userstatus.aUserStatusState
import io.element.android.libraries.designsystem.utils.snackbar.SnackbarMessage
import io.element.android.libraries.matrix.api.user.DisplayedStatus
import io.element.android.libraries.matrix.api.user.MatrixUser
import io.element.android.libraries.matrix.api.user.UserStatus
import io.element.android.libraries.matrix.ui.components.aMatrixUser
import io.element.android.libraries.matrix.ui.components.aMatrixUserList
import io.element.android.libraries.matrix.ui.components.switchaccount.OtherAccount
import io.element.android.libraries.matrix.ui.components.switchaccount.anOtherAccount
import io.element.android.libraries.preferences.api.store.MessageTextSize
import io.element.android.libraries.ui.strings.CommonStrings
import kotlinx.collections.immutable.toImmutableList

open class PreferencesRootStatePreviewParam : PreviewParameterProvider<PreferencesRootState> {
    override val values: Sequence<PreferencesRootState>
        get() = sequenceOf(
            // Nominal state, that a regular user will see if multi account is enabled
            aPreferencesRootState(
                myUser = aMatrixUser(avatarUrl = "anAvatarUrl"),
                version = "Version 1.1 (1)",
                isMultiAccountEnabled = true,
                otherSessions = aMatrixUserList().drop(1).take(1).map { anOtherAccount(it) },
                showAnalyticsSettings = true,
                showLabsItem = true,
            ),
            aPreferencesRootState(
                myUser = aMatrixUser(displayName = null),
                isMultiAccountEnabled = true,
            ),
            aPreferencesRootState(
                isMultiAccountEnabled = true,
                isOtherAccountsSectionExpanded = true,
                otherSessions = aMatrixUserList().drop(1).take(3).map { anOtherAccount(it) },
            ),
            aPreferencesRootState(
                showLabsItem = true,
                snackbarMessage = SnackbarMessage(CommonStrings.common_verification_complete),
            ),
            aPreferencesRootState(
                showAnalyticsSettings = true,
                showDeveloperSettings = true,
            ),
            aPreferencesRootState(userStatusState = aUserStatusState(pickerState = UserStatusPickerState.ShowingPicker)),
            // Minimal state
            aPreferencesRootState(userStatusState = null),
            // Location sharing not available
            aPreferencesRootState(showLocationSettings = false),
            // Other accounts with unread notifications
            aPreferencesRootState(
                isMultiAccountEnabled = true,
                isOtherAccountsSectionExpanded = true,
                otherSessions = aMatrixUserList().drop(1).take(3).zip(listOf(3, 0, 120)) { user, unreadCount ->
                    anOtherAccount(user = user, unreadCount = unreadCount)
                },
            ),
            // Other accounts with a status
            aPreferencesRootState(
                isMultiAccountEnabled = true,
                isOtherAccountsSectionExpanded = true,
                otherSessions = aMatrixUserList().drop(1).take(3).zip(
                    listOf(
                        DisplayedStatus.UserSet(UserStatus(emoji = "🌴", text = "On holiday")),
                        DisplayedStatus.InCall(callJoinedTs = null),
                        null
                    )
                ) { user, displayedStatus ->
                    anOtherAccount(user = user.copy(displayedStatus = displayedStatus))
                },
            ),
            // Message text at the largest size
            aPreferencesRootState(messageTextSize = MessageTextSize.MAX),
            // One account can still be added
            aPreferencesRootState(
                isMultiAccountEnabled = true,
                isOtherAccountsSectionExpanded = true,
                otherSessions = aMatrixUserList().drop(1).take(AuthenticationConfig.MAX_NUMBER_OF_ACCOUNTS - 2).map { anOtherAccount(it) },
            ),
            // Maximum number of accounts reached
            aPreferencesRootState(
                isMultiAccountEnabled = true,
                isOtherAccountsSectionExpanded = true,
                otherSessions = aMatrixUserList().drop(1).take(AuthenticationConfig.MAX_NUMBER_OF_ACCOUNTS - 1).map { anOtherAccount(it) },
            ),
        )
}

fun aPreferencesRootState(
    myUser: MatrixUser = aMatrixUser(),
    preferencesAccountState: PreferencesAccountState = aPreferencesAccountState(),
    version: String = "Version 1.1 (1)",
    isMultiAccountEnabled: Boolean = false,
    isOtherAccountsSectionExpanded: Boolean = false,
    theme: ThemeOption = ThemeOption.System,
    availableThemeOptions: List<ThemeOption> = ThemeOption.entries,
    messageTextSize: Int = MessageTextSize.DEFAULT,
    otherSessions: List<OtherAccount> = emptyList(),
    showAnalyticsSettings: Boolean = false,
    showDeveloperSettings: Boolean = false,
    showLabsItem: Boolean = false,
    showLocationSettings: Boolean = true,
    userStatusState: UserStatusState? = aUserStatusState(),
    snackbarMessage: SnackbarMessage? = null,
    eventSink: (PreferencesRootEvent) -> Unit = {},
) = PreferencesRootState(
    myUser = myUser,
    preferencesAccountState = preferencesAccountState,
    version = version,
    isMultiAccountEnabled = isMultiAccountEnabled,
    theme = theme,
    availableThemeOptions = availableThemeOptions.toImmutableList(),
    messageTextSize = messageTextSize,
    isOtherAccountsSectionExpanded = isOtherAccountsSectionExpanded,
    otherSessions = otherSessions.toImmutableList(),
    showAnalyticsSettings = showAnalyticsSettings,
    showDeveloperSettings = showDeveloperSettings,
    showLabsItem = showLabsItem,
    showLocationSettings = showLocationSettings,
    userStatusState = userStatusState,
    snackbarMessage = snackbarMessage,
    eventSink = eventSink,
)
