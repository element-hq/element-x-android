/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.home.impl.spacefilters

import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.zacsweers.metro.Inject
import io.element.android.libraries.architecture.Presenter
import io.element.android.libraries.di.annotations.SessionCoroutineScope
import io.element.android.libraries.matrix.api.MatrixClient
import io.element.android.libraries.matrix.api.core.RoomId
import io.element.android.libraries.matrix.api.spaces.SpaceServiceFilter
import io.element.android.libraries.preferences.api.store.SessionPreferencesStore
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

@Inject
class SpaceFiltersPresenter(
    private val matrixClient: MatrixClient,
    private val sessionPreferencesStore: SessionPreferencesStore,
    @SessionCoroutineScope private val sessionCoroutineScope: CoroutineScope,
) : Presenter<SpaceFiltersState> {
    @Composable
    override fun present(): SpaceFiltersState {
        val availableFilters by remember {
            matrixClient.spaceService.spaceFiltersFlow.map { it.toImmutableList() }
        }.collectAsState(initial = persistentListOf())

        if (availableFilters.isEmpty()) {
            return SpaceFiltersState.Disabled
        }

        var selectionMode by remember { mutableStateOf<SelectionMode>(SelectionMode.Unselected) }
        var persistedSpaceFilterId by remember { mutableStateOf<RoomId?>(null) }
        var isPersistedFilterLoaded by remember { mutableStateOf(false) }
        // Set once the selection has been resolved by the user or because the selected space is gone,
        // so that the persisted value is not applied again during this composition.
        var isAutoRestoreEnabled by remember { mutableStateOf(true) }

        LaunchedEffect(Unit) {
            sessionPreferencesStore.getSelectedSpaceFilterId().collect { spaceId ->
                persistedSpaceFilterId = spaceId
                isPersistedFilterLoaded = true
            }
        }

        // Restore the space filter that was selected before the app was restarted. The stored space
        // may be missing from an early, partial list of filters, so keep waiting for further emissions.
        LaunchedEffect(isPersistedFilterLoaded, availableFilters, persistedSpaceFilterId, selectionMode) {
            if (!isPersistedFilterLoaded || !isAutoRestoreEnabled) return@LaunchedEffect
            if (selectionMode !is SelectionMode.Unselected) return@LaunchedEffect
            val persistedFilter = persistedSpaceFilterId?.let { spaceId ->
                availableFilters.firstOrNull { it.spaceRoom.roomId == spaceId }
            }
            if (persistedFilter != null) {
                selectionMode = SelectionMode.Selected(persistedFilter)
            }
        }

        fun handleUnselectedEvent(event: SpaceFiltersEvent.Unselected) {
            when (event) {
                SpaceFiltersEvent.Unselected.ShowFilters -> {
                    selectionMode = SelectionMode.Selecting
                }
            }
        }

        fun handleSelectingEvent(event: SpaceFiltersEvent.Selecting) {
            when (event) {
                SpaceFiltersEvent.Selecting.Cancel -> {
                    selectionMode = SelectionMode.Unselected
                }
                is SpaceFiltersEvent.Selecting.SelectFilter -> {
                    isAutoRestoreEnabled = false
                    selectionMode = SelectionMode.Selected(event.spaceFilter)
                    sessionCoroutineScope.launch {
                        sessionPreferencesStore.setSelectedSpaceFilterId(event.spaceFilter.spaceRoom.roomId)
                    }
                }
            }
        }

        fun handleSelectedEvent(event: SpaceFiltersEvent.Selected) {
            when (event) {
                SpaceFiltersEvent.Selected.ClearSelection -> {
                    isAutoRestoreEnabled = false
                    selectionMode = SelectionMode.Unselected
                    sessionCoroutineScope.launch {
                        sessionPreferencesStore.setSelectedSpaceFilterId(null)
                    }
                }
            }
        }

        return when (val mode = selectionMode) {
            SelectionMode.Unselected -> SpaceFiltersState.Unselected(
                eventSink = ::handleUnselectedEvent,
            )
            SelectionMode.Selecting -> {
                val searchQuery = rememberTextFieldState()
                SpaceFiltersState.Selecting(
                    availableFilters = availableFilters,
                    searchQuery = searchQuery,
                    eventSink = ::handleSelectingEvent,
                )
            }
            is SelectionMode.Selected -> {
                var selectedFilter by remember { mutableStateOf(mode.filter) }
                // Makes sure the selectedFilter stays in sync with the available filters
                LaunchedEffect(availableFilters) {
                    val upToDateFilter = availableFilters
                        .firstOrNull { it.spaceRoom.roomId == mode.filter.spaceRoom.roomId }
                    if (upToDateFilter == null) {
                        isAutoRestoreEnabled = false
                        selectionMode = SelectionMode.Unselected
                        sessionCoroutineScope.launch {
                            sessionPreferencesStore.setSelectedSpaceFilterId(null)
                        }
                    } else {
                        selectedFilter = upToDateFilter
                    }
                }
                SpaceFiltersState.Selected(
                    selectedFilter = selectedFilter,
                    eventSink = ::handleSelectedEvent,
                )
            }
        }
    }
}

private sealed interface SelectionMode {
    data object Unselected : SelectionMode
    data object Selecting : SelectionMode
    data class Selected(val filter: SpaceServiceFilter) : SelectionMode
}
