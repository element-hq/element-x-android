/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.designsystem.components.avatar.internal

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.element.android.compound.theme.ElementTheme
import io.element.android.libraries.core.direct.DirectRoute
import io.element.android.libraries.designsystem.theme.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import io.element.android.libraries.designsystem.components.avatar.AvatarData
import io.element.android.libraries.designsystem.components.avatar.AvatarType
import io.element.android.libraries.designsystem.components.avatar.avatarShape

@Composable
internal fun UserAvatar(
    avatarData: AvatarData,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    forcedAvatarSize: Dp? = null,
    hideImage: Boolean = false,
) {
    val reachable by DirectRoute.reachable.collectAsState()
    Box(modifier = modifier) {
        InitialOrImageAvatar(
            avatarData = avatarData,
            hideAvatarImage = hideImage,
            avatarShape = AvatarType.User.avatarShape(),
            contentDescription = contentDescription,
            forcedAvatarSize = forcedAvatarSize,
        )
        if (avatarData.id in reachable) {
            // Reachable directly (iroh) right now.
            val size = forcedAvatarSize ?: avatarData.size.dp
            Text(
                text = "→",
                style = (size.value * 0.3f).coerceAtLeast(9f).sp.let { TextStyle(fontSize = it, lineHeight = it, fontWeight = FontWeight.Bold) },
                color = ElementTheme.colors.iconAccentPrimary,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = size * 0.15f, y = -size * 0.1f)
                    // No backing on the tiny avatars (read receipts): it would hide the avatar itself.
                    .background(if (size >= 24.dp) ElementTheme.colors.bgCanvasDefault else Color.Transparent, CircleShape)
                    .padding(horizontal = 2.dp),
            )
        }
    }
}
