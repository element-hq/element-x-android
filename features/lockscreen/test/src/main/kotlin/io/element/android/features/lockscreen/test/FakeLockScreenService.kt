/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.lockscreen.test

import io.element.android.features.lockscreen.api.LockScreenLockState
import io.element.android.features.lockscreen.api.LockScreenService
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

class FakeLockScreenService : LockScreenService {
    private val isPinSetup = MutableStateFlow(false)
    override val lockState = MutableStateFlow<LockScreenLockState>(LockScreenLockState.Locked())

    override fun onAppObscured(elapsedRealtime: Long) = Unit

    override fun onAppHidden(elapsedRealtime: Long) = Unit

    override fun onAppVisible(elapsedRealtime: Long) = Unit

    override fun cancelPendingLeave() = Unit

    override fun isSetupRequired(): Flow<Boolean> {
        return isPinSetup.map { !it }
    }

    fun setIsPinSetup(isPinSetup: Boolean) {
        this.isPinSetup.value = isPinSetup
    }

    override fun isPinSetup(): Flow<Boolean> {
        return isPinSetup
    }
}
