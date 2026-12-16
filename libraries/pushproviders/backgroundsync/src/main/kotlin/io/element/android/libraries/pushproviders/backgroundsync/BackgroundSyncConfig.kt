/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.pushproviders.backgroundsync

object BackgroundSyncConfig {
    /**
     * Stored as the push provider name of the sessions using it, so it must never change.
     */
    const val NAME = "BackgroundSync"

    /**
     * Last, so the providers relying on a push gateway are preferred when a provider is picked automatically.
     */
    const val INDEX = 2

    /**
     * Stored as the distributor value of the sessions using it, so it must never change.
     */
    const val DISTRIBUTOR_VALUE = "BackgroundSync"
}
