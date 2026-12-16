/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.designsystem.components

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.unit.dp
import io.element.android.compound.theme.ElementTheme
import io.element.android.libraries.designsystem.theme.components.Icon
import io.element.android.libraries.designsystem.utils.CommonDrawables

/** Marks an invisible chat (Hadron): a room held by its members' devices, which no server sees. */
@Composable
fun InvisibleBadge(modifier: Modifier = Modifier) {
    Icon(
        modifier = modifier.size(16.dp),
        imageVector = ImageVector.vectorResource(CommonDrawables.ic_invisible),
        tint = ElementTheme.colors.iconSecondary,
        contentDescription = "Invisible chat",
    )
}
