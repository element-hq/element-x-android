/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2024, 2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.lockscreen.impl.unlock.activity

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.RequiresApi
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.withResumed
import dev.zacsweers.metro.Inject
import io.element.android.compound.colors.SemanticColorsLightDark
import io.element.android.features.enterprise.api.EnterpriseService
import io.element.android.features.lockscreen.api.LockScreenLockState
import io.element.android.features.lockscreen.api.handleSecureFlag
import io.element.android.features.lockscreen.impl.DefaultLockScreenService
import io.element.android.features.lockscreen.impl.unlock.PinUnlockPresenter
import io.element.android.features.lockscreen.impl.unlock.PinUnlockView
import io.element.android.features.lockscreen.impl.unlock.di.PinUnlockBindings
import io.element.android.libraries.architecture.bindings
import io.element.android.libraries.core.meta.BuildMeta
import io.element.android.libraries.designsystem.theme.ElementThemeApp
import io.element.android.libraries.featureflag.api.FeatureFlagService
import io.element.android.libraries.preferences.api.store.AppPreferencesStore

class PinUnlockActivity : AppCompatActivity() {
    internal companion object {
        fun newIntent(context: Context): Intent {
            return Intent(context, PinUnlockActivity::class.java)
        }
    }

    @Inject lateinit var presenterFactory: PinUnlockPresenter.Factory
    @Inject lateinit var lockScreenService: DefaultLockScreenService
    @Inject lateinit var appPreferencesStore: AppPreferencesStore
    @Inject lateinit var featureFlagService: FeatureFlagService
    @Inject lateinit var enterpriseService: EnterpriseService
    @Inject lateinit var buildMeta: BuildMeta

    private var isObscured by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        bindings<PinUnlockBindings>().inject(this)
        lockScreenService.handleSecureFlag(this)
        addOnUserLeaveHintListener {
            if (!isFinishing && !isInMultiWindowMode) lockScreenService.onAppHidden()
        }
        val presenter = presenterFactory.create(forDeviceUnlock = false)
        setContent {
            if (isObscured) return@setContent
            val colors by remember {
                enterpriseService.semanticColorsFlow(sessionId = null)
            }.collectAsState(SemanticColorsLightDark.default)
            ElementThemeApp(
                appPreferencesStore = appPreferencesStore,
                featureFlagService = featureFlagService,
                compoundLight = colors.light,
                compoundDark = colors.dark,
                buildMeta = buildMeta,
            ) {
                when (val request = lockScreenService.lockState.collectAsState().value) {
                    LockScreenLockState.Checking,
                    LockScreenLockState.Hidden,
                    LockScreenLockState.Obscured -> Unit
                    LockScreenLockState.Unlocked -> LaunchedEffect(Unit) { finish() }
                    is LockScreenLockState.Locked -> key(request) {
                        val state = presenter.present()
                        if (state.isUnlocked) {
                            LaunchedEffect(request) {
                                lifecycle.withResumed { lockScreenService.unlock(request) }
                            }
                        }
                        PinUnlockView(state = state, isInAppUnlock = false, onCancel = {})
                    }
                }
            }
        }
        onBackPressedDispatcher.addCallback(this) { moveTaskToBack(true) }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    override fun onTopResumedActivityChanged(isTopResumedActivity: Boolean) {
        super.onTopResumedActivityChanged(isTopResumedActivity)
        isObscured = !isTopResumedActivity && !isInMultiWindowMode
    }

    override fun onResume() {
        super.onResume()
        lockScreenService.onAppVisible()
    }

    override fun onStop() {
        super.onStop()
        if (!isFinishing && !isChangingConfigurations) lockScreenService.onAppHidden()
    }
}
