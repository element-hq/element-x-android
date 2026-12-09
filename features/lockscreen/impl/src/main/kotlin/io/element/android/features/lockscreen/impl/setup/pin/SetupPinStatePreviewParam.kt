/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.lockscreen.impl.setup.pin

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import io.element.android.features.lockscreen.impl.pin.model.PinEntry
import io.element.android.features.lockscreen.impl.setup.pin.validation.SetupPinFailure

open class SetupPinStatePreviewParam : PreviewParameterProvider<SetupPinState> {
    override val values: Sequence<SetupPinState>
        get() = sequenceOf(
            aSetupPinState(),
            aSetupPinState(
                choosePinEntry = "12"
            ),
            aSetupPinState(
                choosePinEntry = "1789",
                isConfirmationStep = true,
            ),
            aSetupPinState(
                choosePinEntry = "1789",
                confirmPinEntry = "1788",
                isConfirmationStep = true,
                creationFailure = SetupPinFailure.PinsDoNotMatch
            ),
            aSetupPinState(
                choosePinEntry = "1111",
                creationFailure = SetupPinFailure.ForbiddenPin
            ),
        )
}

fun aSetupPinState(
    choosePinEntry: String = "",
    confirmPinEntry: String = "",
    isConfirmationStep: Boolean = false,
    creationFailure: SetupPinFailure? = null,
) = SetupPinState(
    choosePinTextFieldState = TextFieldState(choosePinEntry),
    confirmPinTextFieldState = TextFieldState(confirmPinEntry),
    choosePinEntry = PinEntry.createEmpty(4).fillWith(choosePinEntry),
    confirmPinEntry = PinEntry.createEmpty(4).fillWith(confirmPinEntry),
    isConfirmationStep = isConfirmationStep,
    setupPinFailure = creationFailure,
    appName = "Element",
    eventSink = {}
)
