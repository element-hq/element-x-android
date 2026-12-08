/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.ui.room.address

import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.element.android.compound.theme.ElementTheme
import io.element.android.libraries.designsystem.preview.ElementPreview
import io.element.android.libraries.designsystem.preview.PreviewsDayNight
import io.element.android.libraries.designsystem.theme.components.Text
import io.element.android.libraries.designsystem.theme.components.TextField
import io.element.android.libraries.designsystem.theme.components.TextFieldValidity
import io.element.android.libraries.matrix.ui.R
import io.element.android.libraries.testtags.TestTags
import io.element.android.libraries.testtags.testTag

@Composable
fun RoomAddressField(
    state: TextFieldState,
    homeserverName: String,
    addressValidity: RoomAddressValidity,
    label: String?,
    supportingText: String,
    modifier: Modifier = Modifier,
    inputTransformation: InputTransformation? = null,
) {
    TextField(
        modifier = modifier.testTag(TestTags.roomAddressField),
        state = state,
        label = label,
        leadingIcon = { RoomAddressPrefix() },
        trailingIcon = { RoomAddressSuffix(homeserverName) },
        supportingText = addressValidity.supportingText(supportingText),
        validity = addressValidity.textFieldValidity(),
        lineLimits = TextFieldLineLimits.SingleLine,
        inputTransformation = inputTransformation,
    )
}

@Composable
private fun RoomAddressPrefix() {
    Text(
        text = "#",
        style = ElementTheme.typography.fontBodyLgMedium,
        color = ElementTheme.colors.textSecondary,
    )
}

@Composable
private fun RoomAddressSuffix(homeserverName: String) {
    Text(
        text = homeserverName,
        style = ElementTheme.typography.fontBodyLgMedium,
        color = ElementTheme.colors.textSecondary,
    )
}

@Composable
@ReadOnlyComposable
private fun RoomAddressValidity.supportingText(default: String): String = when (this) {
    RoomAddressValidity.InvalidSymbols -> stringResource(R.string.error_room_address_invalid_symbols)
    RoomAddressValidity.NotAvailable -> stringResource(R.string.error_room_address_already_exists)
    RoomAddressValidity.Unknown,
    RoomAddressValidity.Valid -> default
}

private fun RoomAddressValidity.textFieldValidity(): TextFieldValidity = when (this) {
    RoomAddressValidity.InvalidSymbols, RoomAddressValidity.NotAvailable -> TextFieldValidity.Invalid
    RoomAddressValidity.Unknown,
    RoomAddressValidity.Valid -> TextFieldValidity.None
}

@PreviewsDayNight
@Composable
internal fun RoomAddressFieldPreview() = ElementPreview {
    RoomAddressField(
        state = rememberTextFieldState("room"),
        homeserverName = "element.io",
        addressValidity = RoomAddressValidity.Valid,
        label = "Room address",
        supportingText = "This is the address that people will use to join your room",
    )
}
