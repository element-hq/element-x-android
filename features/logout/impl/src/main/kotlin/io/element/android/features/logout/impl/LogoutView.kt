/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.logout.impl

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.unit.dp
import io.element.android.compound.tokens.generated.CompoundIcons
import io.element.android.libraries.designsystem.atomic.molecules.ButtonColumnMolecule
import io.element.android.libraries.designsystem.atomic.molecules.IconTitleSubtitleMolecule
import io.element.android.libraries.designsystem.components.BigIcon
import io.element.android.libraries.designsystem.components.ProgressDialog
import io.element.android.libraries.designsystem.components.dialogs.ConfirmationDialog
import io.element.android.libraries.designsystem.components.dialogs.ErrorDialog
import io.element.android.libraries.designsystem.components.dialogs.RetryDialog
import io.element.android.libraries.designsystem.preview.ElementPreview
import io.element.android.libraries.designsystem.preview.PreviewsDayNight
import io.element.android.libraries.designsystem.theme.components.Button
import io.element.android.libraries.designsystem.theme.components.IconSource
import io.element.android.libraries.designsystem.theme.components.ModalBottomSheet
import io.element.android.libraries.designsystem.theme.components.OutlinedButton
import io.element.android.libraries.designsystem.theme.components.TextButton
import io.element.android.libraries.matrix.api.user.MatrixUser
import io.element.android.libraries.matrix.ui.components.accountinfo.AccountInfoCard
import io.element.android.libraries.matrix.ui.components.accountinfo.AccountInfoCardMode
import io.element.android.libraries.matrix.ui.components.accountinfo.AccountInfoCardState
import io.element.android.libraries.testtags.TestTags
import io.element.android.libraries.testtags.testTag
import io.element.android.libraries.ui.strings.CommonStrings

/**
 * What the user is shown before the device is removed, over the screen they started from.
 * The views only draw dialogs and sheets, so the screen behind them stays visible.
 */
@Composable
fun LogoutView(
    state: LogoutState,
    onDismiss: () -> Unit,
    onGenerateRecoveryKeyClick: (isReplacingExistingKey: Boolean) -> Unit,
    onCheckRecoveryKeyClick: () -> Unit,
    onOpenSettingsClick: () -> Unit,
    onLearnMoreClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val eventSink = state.eventSink
    val onLogoutClick = { eventSink(LogoutEvent.Logout(ignoreSdkError = false)) }

    when {
        state.logoutAction.isLoading() -> ProgressDialog(
            modifier = modifier,
            text = stringResource(id = R.string.screen_signout_in_progress_dialog_content),
        )
        state.logoutAction.isFailure() -> RetryDialog(
            modifier = modifier,
            title = stringResource(id = CommonStrings.dialog_title_error),
            content = stringResource(id = CommonStrings.error_unknown),
            retryText = stringResource(id = CommonStrings.action_signout_anyway),
            onRetry = { eventSink(LogoutEvent.Logout(ignoreSdkError = true)) },
            onDismiss = { eventSink(LogoutEvent.CloseDialogs) },
        )
        else -> when (state.confirmation) {
            LogoutConfirmation.Loading -> ProgressDialog(
                modifier = modifier,
                showCancelButton = true,
                onDismissRequest = onDismiss,
            )
            LogoutConfirmation.WaitingForBackup -> ProgressDialog(
                modifier = modifier,
                text = stringResource(id = R.string.screen_signout_in_progress_dialog_content),
                showCancelButton = true,
                onDismissRequest = onDismiss,
            )
            LogoutConfirmation.OtherVerifiedDevice -> OtherVerifiedDeviceSheet(
                modifier = modifier,
                currentUser = state.currentUser,
                onDismiss = onDismiss,
                onLogoutClick = onLogoutClick,
            )
            LogoutConfirmation.KeyBackupDisabled -> ConfirmationDialog(
                modifier = modifier,
                title = stringResource(id = R.string.screen_signout_key_backup_disabled_title),
                content = stringResource(id = R.string.screen_signout_key_backup_disabled_subtitle),
                submitText = stringResource(id = CommonStrings.action_remove),
                cancelText = stringResource(id = CommonStrings.common_settings),
                destructiveSubmit = true,
                onSubmitClick = onLogoutClick,
                onCancelClick = onOpenSettingsClick,
                onDismiss = onDismiss,
            )
            LogoutConfirmation.BackupOngoing -> ErrorDialog(
                modifier = modifier,
                title = stringResource(id = R.string.screen_signout_key_backup_ongoing_title),
                content = stringResource(id = R.string.screen_signout_key_backup_ongoing_subtitle),
                onSubmit = onDismiss,
            )
            LogoutConfirmation.BackupOffline -> ErrorDialog(
                modifier = modifier,
                title = stringResource(id = R.string.screen_signout_key_backup_offline_title),
                content = stringResource(id = R.string.screen_signout_key_backup_offline_subtitle),
                onSubmit = onDismiss,
            )
            LogoutConfirmation.RecoveryKeyOnly -> RecoveryKeyOnlySheet(
                modifier = modifier,
                currentUser = state.currentUser,
                onDismiss = onDismiss,
                onLogoutClick = onLogoutClick,
                onCheckRecoveryKeyClick = onCheckRecoveryKeyClick,
                onGenerateRecoveryKeyClick = { onGenerateRecoveryKeyClick(true) },
            )
            LogoutConfirmation.NoRecovery -> NoRecoverySheet(
                modifier = modifier,
                currentUser = state.currentUser,
                onDismiss = onDismiss,
                onLogoutClick = onLogoutClick,
                onGenerateRecoveryKeyClick = { onGenerateRecoveryKeyClick(false) },
                onLearnMoreClick = onLearnMoreClick,
            )
        }
    }
}

/**
 * Ref: https://www.figma.com/design/hDUT4q0pynhkbmB5s56GN8/ER-162--Recovery-Key-Usability---Management?node-id=2024-8528
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OtherVerifiedDeviceSheet(
    currentUser: MatrixUser,
    onDismiss: () -> Unit,
    onLogoutClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ModalBottomSheet(
        modifier = modifier,
        onDismissRequest = onDismiss,
        scrollable = true,
        // Skip the partially expanded state, which would hide the buttons below the fold.
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
    ) {
        IconTitleSubtitleMolecule(
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
            title = stringResource(id = R.string.screen_signout_other_verified_device_dialog_title),
            subTitle = stringResource(id = R.string.screen_signout_other_verified_device_dialog_content),
            iconStyle = BigIcon.Style.Default(CompoundIcons.InfoSolid()),
        )
        CurrentAccountInfo(currentUser)
        ButtonColumnMolecule(
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 32.dp, bottom = 16.dp),
        ) {
            Button(
                text = stringResource(id = CommonStrings.action_remove),
                destructive = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(TestTags.signOut),
                onClick = onLogoutClick,
            )
            TextButton(
                text = stringResource(id = CommonStrings.action_cancel),
                modifier = Modifier.fillMaxWidth(),
                onClick = onDismiss,
            )
        }
    }
}

/**
 * Ref: https://www.figma.com/design/hDUT4q0pynhkbmB5s56GN8/ER-162--Recovery-Key-Usability---Management?node-id=1972-55344
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RecoveryKeyOnlySheet(
    currentUser: MatrixUser,
    onDismiss: () -> Unit,
    onLogoutClick: () -> Unit,
    onCheckRecoveryKeyClick: () -> Unit,
    onGenerateRecoveryKeyClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ModalBottomSheet(
        modifier = modifier,
        onDismissRequest = onDismiss,
        scrollable = true,
        // Skip the partially expanded state, which would hide the buttons below the fold.
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
    ) {
        IconTitleSubtitleMolecule(
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
            title = stringResource(id = R.string.screen_signout_save_recovery_key_title),
            subTitle = stringResource(id = R.string.screen_signout_save_recovery_key_subtitle),
            iconStyle = BigIcon.Style.Default(CompoundIcons.InfoSolid()),
        )
        CurrentAccountInfo(currentUser)
        ButtonColumnMolecule(
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 32.dp, bottom = 16.dp),
        ) {
            Button(
                text = stringResource(id = R.string.screen_signout_save_recovery_key_action_continue),
                destructive = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(TestTags.signOut),
                onClick = onLogoutClick,
            )
            OutlinedButton(
                text = stringResource(id = R.string.screen_signout_save_recovery_key_action_check),
                modifier = Modifier.fillMaxWidth(),
                onClick = onCheckRecoveryKeyClick,
            )
            TextButton(
                text = stringResource(id = R.string.screen_signout_save_recovery_key_action_generate),
                modifier = Modifier.fillMaxWidth(),
                onClick = onGenerateRecoveryKeyClick,
            )
        }
    }
}

/**
 * Ref: https://www.figma.com/design/hDUT4q0pynhkbmB5s56GN8/ER-162--Recovery-Key-Usability---Management?node-id=1972-55439
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NoRecoverySheet(
    currentUser: MatrixUser,
    onDismiss: () -> Unit,
    onLogoutClick: () -> Unit,
    onGenerateRecoveryKeyClick: () -> Unit,
    onLearnMoreClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ModalBottomSheet(
        modifier = modifier,
        onDismissRequest = onDismiss,
        scrollable = true,
        // Skip the partially expanded state, which would hide the buttons below the fold.
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
    ) {
        IconTitleSubtitleMolecule(
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
            title = stringResource(id = R.string.screen_signout_recovery_disabled_title),
            subTitle = stringResource(id = R.string.screen_signout_recovery_disabled_subtitle),
            iconStyle = BigIcon.Style.AlertSolid,
        )
        TextButton(
            text = stringResource(id = CommonStrings.action_learn_more),
            modifier = Modifier.fillMaxWidth(),
            onClick = onLearnMoreClick,
        )
        CurrentAccountInfo(currentUser)
        ButtonColumnMolecule(
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 32.dp, bottom = 16.dp),
        ) {
            Button(
                text = stringResource(id = R.string.screen_chat_backup_recovery_action_setup),
                leadingIcon = IconSource.Vector(CompoundIcons.Key()),
                modifier = Modifier.fillMaxWidth(),
                onClick = onGenerateRecoveryKeyClick,
            )
            TextButton(
                text = stringResource(id = CommonStrings.action_signout_anyway),
                destructive = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(TestTags.signOut),
                onClick = onLogoutClick,
            )
        }
    }
}

@Composable
private fun CurrentAccountInfo(currentUser: MatrixUser) {
    AccountInfoCard(
        state = AccountInfoCardState(
            matrixUser = currentUser,
            mode = AccountInfoCardMode.Simple,
        ),
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@PreviewsDayNight
@Composable
internal fun LogoutViewPreview(
    @PreviewParameter(LogoutStatePreviewParam::class) state: LogoutState,
) = ElementPreview(fillMaxSize = true) {
    LogoutView(
        state = state,
        onDismiss = {},
        onGenerateRecoveryKeyClick = {},
        onCheckRecoveryKeyClick = {},
        onOpenSettingsClick = {},
        onLearnMoreClick = {},
    )
}
