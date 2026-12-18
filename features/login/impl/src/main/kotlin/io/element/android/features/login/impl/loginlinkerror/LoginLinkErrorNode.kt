/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.login.impl.loginlinkerror

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.bumble.appyx.core.modality.BuildContext
import com.bumble.appyx.core.node.Node
import com.bumble.appyx.core.plugin.Plugin
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedInject
import io.element.android.annotations.ContributesNode
import io.element.android.features.login.api.LoginLinkError
import io.element.android.features.login.api.LoginLinkErrorEntryPoint
import io.element.android.libraries.androidutils.system.openGooglePlay
import io.element.android.libraries.architecture.NodeInputs
import io.element.android.libraries.architecture.callback
import io.element.android.libraries.architecture.inputs

@ContributesNode(AppScope::class)
@AssistedInject
class LoginLinkErrorNode(
    @Assisted buildContext: BuildContext,
    @Assisted plugins: List<Plugin>,
) : Node(
    buildContext = buildContext,
    plugins = plugins,
) {
    data class Inputs(
        val error: LoginLinkError,
    ) : NodeInputs

    private val callback: LoginLinkErrorEntryPoint.Callback = callback()
    private val inputs: Inputs = inputs()

    @Composable
    override fun View(modifier: Modifier) {
        val context = LocalContext.current
        LoginLinkErrorView(
            error = inputs.error,
            onOpenGooglePlay = { applicationId ->
                context.openGooglePlay(applicationId)
                callback.onDone()
            },
            onDone = callback::onDone,
            modifier = modifier,
        )
    }
}
