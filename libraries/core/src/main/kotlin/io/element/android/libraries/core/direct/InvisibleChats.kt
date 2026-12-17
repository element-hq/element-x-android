/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.core.direct

/** Shown wherever an invisible chat is created. */
const val INVISIBLE_CHAT_WARNING = "Experimental. An invisible chat exists only on its members' devices: nothing is kept on a server, " +
    "so it cannot be restored if every member signs out or loses their device, and it may stop working or be lost as Element Tachyon changes."

/**
 * What went wrong with an invisible chat, in words the user can act on: the SDK's own account of it, reworded
 * where we know the remedy. Null if [isInvisible] is false and the error is not one we know to be about them.
 */
fun invisibleChatFailure(error: Throwable, isInvisible: Boolean): String? {
    val text = error.message ?: error.toString()
    return when {
        "no succession key" in text -> "Recovery has to be set up on this account before it can use invisible chats."
        "no key package" in text || "no cross-signing identity" in text ->
            "This person can't be invited to an invisible chat yet. They need to be signed in to an app that supports them " +
                "with the same encryption, such as Element Tachyon, with recovery set up."
        "could not be resolved" in text || "unknown room" in text -> "This device no longer holds that invisible chat. Ask to be invited again."
        isInvisible -> "The invisible chat could not do that: $text"
        else -> null
    }
}
