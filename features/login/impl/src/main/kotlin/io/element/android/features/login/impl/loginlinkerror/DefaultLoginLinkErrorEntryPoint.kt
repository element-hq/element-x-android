/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.login.impl.loginlinkerror

import com.bumble.appyx.core.modality.BuildContext
import com.bumble.appyx.core.node.Node
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import io.element.android.features.login.api.LoginLinkErrorEntryPoint
import io.element.android.libraries.architecture.createNode

@ContributesBinding(AppScope::class)
class DefaultLoginLinkErrorEntryPoint : LoginLinkErrorEntryPoint {
    override fun createNode(
        parentNode: Node,
        buildContext: BuildContext,
        params: LoginLinkErrorEntryPoint.Params,
        callback: LoginLinkErrorEntryPoint.Callback,
    ): Node {
        return parentNode.createNode<LoginLinkErrorNode>(
            buildContext = buildContext,
            plugins = listOf(
                LoginLinkErrorNode.Inputs(error = params.error),
                callback,
            ),
        )
    }
}
