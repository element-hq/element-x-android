/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2024, 2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.licenses.impl.list

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedInject
import io.element.android.annotations.ContributesNode
import io.element.android.features.licenses.impl.model.DependencyLicenseItem
import io.element.android.libraries.architecture.nav3.BuildContext
import io.element.android.libraries.architecture.nav3.Node
import io.element.android.libraries.architecture.nav3.Plugin
import io.element.android.libraries.architecture.nav3.callback

@ContributesNode(AppScope::class)
@AssistedInject
class DependencyLicensesListNode(
    @Assisted buildContext: BuildContext,
    @Assisted plugins: List<Plugin>,
    private val presenter: DependencyLicensesListPresenter,
) : Node(
    buildContext = buildContext,
    plugins = plugins
) {
    interface Callback : Plugin {
        fun navigateToLicense(license: DependencyLicenseItem)
    }

    private val callback: Callback = callback()

    @Composable
    override fun View(modifier: Modifier) {
        val state = presenter.present()
        DependencyLicensesListView(
            state = state,
            onBackClick = ::navigateUp,
            onOpenLicense = callback::navigateToLicense,
        )
    }
}
