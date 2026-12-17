/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.core.direct

import kotlinx.coroutines.flow.MutableStateFlow

/**
 * What the direct (iroh) route knows, for the timeline and avatars to show.
 * ponytail: globals fed by the one live RustMatrixClient; inject them if two sessions are ever live at once.
 */
object DirectRoute {
    /** The users a device of whom answered or sent directly in the last few minutes. */
    val reachable = MutableStateFlow<Set<String>>(emptySet())

    /** Whether the event first reached this device directly, not by the server (forgotten at a restart). */
    @Volatile var arrived: (String) -> Boolean = { false }
}
