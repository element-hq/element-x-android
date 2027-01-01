/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.securebackup.impl.passwordmanager

import com.google.common.truth.Truth.assertThat
import io.element.android.features.enterprise.test.FakeEnterpriseService
import io.element.android.libraries.featureflag.api.FeatureFlags
import io.element.android.libraries.featureflag.test.FakeFeatureFlagService
import io.element.android.libraries.matrix.test.A_SESSION_ID
import io.element.android.libraries.preferences.test.InMemorySessionPreferencesStore
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test

class DefaultRecoveryKeyPasswordManagerTest {
    @Test
    fun `isEnabled follows the feature flag`() = runTest {
        val featureFlagService = FakeFeatureFlagService(initialState = mapOf(FeatureFlags.RecoveryKeyPasswordManager.key to true))
        val passwordManager = createPasswordManager(featureFlagService = featureFlagService)
        runCurrent()
        assertThat(passwordManager.isEnabled.value).isTrue()

        featureFlagService.setFeatureEnabled(FeatureFlags.RecoveryKeyPasswordManager, false)
        runCurrent()
        assertThat(passwordManager.isEnabled.value).isFalse()
    }

    @Test
    fun `isEnabled is false when the deployment doesn't allow it`() = runTest {
        val passwordManager = createPasswordManager(
            featureFlagService = FakeFeatureFlagService(initialState = mapOf(FeatureFlags.RecoveryKeyPasswordManager.key to true)),
            enterpriseService = FakeEnterpriseService(isRecoveryKeyPasswordManagerAllowedResult = { false }),
        )
        runCurrent()
        assertThat(passwordManager.isEnabled.value).isFalse()
    }

    @Test
    fun `hasSavedRecoveryKey reads the account's flag`() = runTest {
        val passwordManager = createPasswordManager(
            sessionPreferencesStore = InMemorySessionPreferencesStore(isRecoveryKeySavedToPasswordManager = true),
        )
        assertThat(passwordManager.hasSavedRecoveryKey()).isTrue()
    }

    private fun TestScope.createPasswordManager(
        featureFlagService: FakeFeatureFlagService = FakeFeatureFlagService(),
        enterpriseService: FakeEnterpriseService = FakeEnterpriseService(isRecoveryKeyPasswordManagerAllowedResult = { true }),
        sessionPreferencesStore: InMemorySessionPreferencesStore = InMemorySessionPreferencesStore(),
    ) = DefaultRecoveryKeyPasswordManager(
        sessionId = A_SESSION_ID,
        sessionPreferencesStore = sessionPreferencesStore,
        enterpriseService = enterpriseService,
        featureFlagService = featureFlagService,
        sessionCoroutineScope = backgroundScope,
    )
}
