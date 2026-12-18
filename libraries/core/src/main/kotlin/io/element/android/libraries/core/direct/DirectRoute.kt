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

    /**
     * Where a message this device sent in an invisible chat has got to: each user it is for is in one of the four.
     * [direct]: a device of theirs took it from this one. [server]: our homeserver took a copy for them.
     * [relayed]: another member gave it to them. [pending]: nobody has yet.
     */
    data class Delivery(val direct: List<String>, val server: List<String>, val relayed: List<String>, val pending: List<String>)

    /** The [Delivery] of an event, null for one this device did not send in an invisible chat. */
    @Volatile var delivery: (String) -> Delivery? = { null }

    /** Changes whenever a [delivery] does. */
    val deliveryVersion = MutableStateFlow(0L)

    /** The name of our homeserver, which [Delivery.server] is about. */
    @Volatile var serverName: String = ""
}
