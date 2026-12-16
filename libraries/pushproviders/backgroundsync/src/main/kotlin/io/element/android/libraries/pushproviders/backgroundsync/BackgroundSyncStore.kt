/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.pushproviders.backgroundsync

import android.content.SharedPreferences
import androidx.core.content.edit
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.SingleIn
import io.element.android.libraries.matrix.api.core.SessionId
import io.element.android.libraries.pushproviders.api.BackgroundSyncSessions
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Persists the sessions which selected the background sync push provider.
 */
interface BackgroundSyncStore : BackgroundSyncSessions {
    /**
     * @param sessionId the session which selected the background sync push provider.
     */
    fun add(sessionId: SessionId)

    /**
     * @param sessionId the session which no longer uses the background sync push provider, or which has been removed.
     */
    fun remove(sessionId: SessionId)
}

@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
class SharedPreferencesBackgroundSyncStore(
    private val sharedPreferences: SharedPreferences,
) : BackgroundSyncStore {
    private val sessionIdsFlow = MutableStateFlow(
        sharedPreferences.getStringSet(PREFS_SESSION_IDS, emptySet()).orEmpty().map(::SessionId).toSet()
    )

    override val sessionIds: StateFlow<Set<SessionId>> = sessionIdsFlow.asStateFlow()

    override fun add(sessionId: SessionId) = edit { it + sessionId }

    override fun remove(sessionId: SessionId) = edit { it - sessionId }

    private fun edit(block: (Set<SessionId>) -> Set<SessionId>) {
        sessionIdsFlow.update { current ->
            block(current).also { newValue ->
                sharedPreferences.edit {
                    putStringSet(PREFS_SESSION_IDS, newValue.map { it.value }.toSet())
                }
            }
        }
    }

    companion object {
        private const val PREFS_SESSION_IDS = "BACKGROUND_SYNC_SESSION_IDS"
    }
}
