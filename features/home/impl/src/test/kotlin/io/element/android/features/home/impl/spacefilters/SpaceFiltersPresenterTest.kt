/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.home.impl.spacefilters

import com.google.common.truth.Truth.assertThat
import io.element.android.libraries.matrix.api.core.RoomId
import io.element.android.libraries.matrix.test.FakeMatrixClient
import io.element.android.libraries.matrix.test.spaces.FakeSpaceService
import io.element.android.libraries.preferences.test.InMemorySessionPreferencesStore
import io.element.android.tests.testutils.awaitLastSequentialItem
import io.element.android.tests.testutils.test
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SpaceFiltersPresenterTest {
    @Test
    fun `present - when available filters is empty returns Disabled state`() = runTest {
        val presenter = createSpaceFiltersPresenter()
        presenter.test {
            val state = awaitLastSequentialItem()
            assertThat(state).isEqualTo(SpaceFiltersState.Disabled)
        }
    }

    @Test
    fun `present - when filters exist returns Unselected state`() = runTest {
        val spaceFilter = aSpaceServiceFilter(displayName = "Test Space")
        val spaceService = FakeSpaceService()
        val matrixClient = FakeMatrixClient(spaceService = spaceService)

        val presenter = createSpaceFiltersPresenter(
            matrixClient = matrixClient,
        )
        presenter.test {
            // Emit filters
            spaceService.emitSpaceFilters(listOf(spaceFilter))

            val state = awaitLastSequentialItem()
            assertThat(state).isInstanceOf(SpaceFiltersState.Unselected::class.java)
        }
    }

    @Test
    fun `present - ShowFilters event transitions from Unselected to Selecting`() = runTest {
        val spaceFilter = aSpaceServiceFilter(displayName = "Test Space")
        val spaceService = FakeSpaceService()
        val matrixClient = FakeMatrixClient(spaceService = spaceService)

        val presenter = createSpaceFiltersPresenter(
            matrixClient = matrixClient,
        )
        presenter.test {
            // Emit filters first
            spaceService.emitSpaceFilters(listOf(spaceFilter))

            val unselectedState = awaitLastSequentialItem() as SpaceFiltersState.Unselected
            unselectedState.eventSink(SpaceFiltersEvent.Unselected.ShowFilters)

            val selectingState = awaitLastSequentialItem()
            assertThat(selectingState).isInstanceOf(SpaceFiltersState.Selecting::class.java)
        }
    }

    @Test
    fun `present - Cancel event in Selecting state transitions back to Unselected`() = runTest {
        val spaceFilter = aSpaceServiceFilter(displayName = "Test Space")
        val spaceService = FakeSpaceService()
        val matrixClient = FakeMatrixClient(spaceService = spaceService)

        val presenter = createSpaceFiltersPresenter(
            matrixClient = matrixClient,
        )
        presenter.test {
            // Emit filters first
            spaceService.emitSpaceFilters(listOf(spaceFilter))

            // Start in Unselected
            val unselectedState = awaitLastSequentialItem() as SpaceFiltersState.Unselected
            unselectedState.eventSink(SpaceFiltersEvent.Unselected.ShowFilters)

            // Now in Selecting
            val selectingState = awaitLastSequentialItem() as SpaceFiltersState.Selecting
            selectingState.eventSink(SpaceFiltersEvent.Selecting.Cancel)

            // Back to Unselected
            val finalState = awaitLastSequentialItem()
            assertThat(finalState).isInstanceOf(SpaceFiltersState.Unselected::class.java)
        }
    }

    @Test
    fun `present - SelectFilter event in Selecting state transitions to Selected`() = runTest {
        val spaceFilter = aSpaceServiceFilter(displayName = "Test Space")
        val spaceService = FakeSpaceService()
        val matrixClient = FakeMatrixClient(spaceService = spaceService)

        val presenter = createSpaceFiltersPresenter(
            matrixClient = matrixClient,
        )
        presenter.test {
            // Emit filters first
            spaceService.emitSpaceFilters(listOf(spaceFilter))

            // Start in Unselected
            val unselectedState = awaitLastSequentialItem() as SpaceFiltersState.Unselected
            unselectedState.eventSink(SpaceFiltersEvent.Unselected.ShowFilters)

            // Now in Selecting
            val selectingState = awaitLastSequentialItem() as SpaceFiltersState.Selecting
            selectingState.eventSink(SpaceFiltersEvent.Selecting.SelectFilter(spaceFilter))

            // Now in Selected
            val selectedState = awaitLastSequentialItem() as SpaceFiltersState.Selected
            assertThat(selectedState.selectedFilter).isEqualTo(spaceFilter)
        }
    }

    @Test
    fun `present - ClearSelection event in Selected state transitions back to Unselected`() = runTest {
        val spaceFilter = aSpaceServiceFilter(displayName = "Test Space")
        val spaceService = FakeSpaceService()
        val matrixClient = FakeMatrixClient(spaceService = spaceService)

        val presenter = createSpaceFiltersPresenter(
            matrixClient = matrixClient,
        )
        presenter.test {
            // Emit filters first
            spaceService.emitSpaceFilters(listOf(spaceFilter))

            // Start in Unselected
            val unselectedState = awaitLastSequentialItem() as SpaceFiltersState.Unselected
            unselectedState.eventSink(SpaceFiltersEvent.Unselected.ShowFilters)

            // Now in Selecting
            val selectingState = awaitLastSequentialItem() as SpaceFiltersState.Selecting
            selectingState.eventSink(SpaceFiltersEvent.Selecting.SelectFilter(spaceFilter))

            // Now in Selected
            val selectedState = awaitLastSequentialItem() as SpaceFiltersState.Selected
            selectedState.eventSink(SpaceFiltersEvent.Selected.ClearSelection)

            // Back to Unselected
            val finalState = awaitLastSequentialItem()
            assertThat(finalState).isInstanceOf(SpaceFiltersState.Unselected::class.java)
        }
    }

    @Test
    fun `present - available filters are passed from SpaceService`() = runTest {
        val spaceFilter1 = aSpaceServiceFilter(displayName = "Work", roomId = RoomId("!work:example.com"))
        val spaceFilter2 = aSpaceServiceFilter(displayName = "Personal", roomId = RoomId("!personal:example.com"))
        val spaceFilters = listOf(spaceFilter1, spaceFilter2)

        val spaceService = FakeSpaceService()
        val matrixClient = FakeMatrixClient(spaceService = spaceService)

        val presenter = createSpaceFiltersPresenter(
            matrixClient = matrixClient,
        )
        presenter.test {
            // Emit space filters
            spaceService.emitSpaceFilters(spaceFilters)

            // Start in Unselected
            val unselectedState = awaitLastSequentialItem() as SpaceFiltersState.Unselected
            unselectedState.eventSink(SpaceFiltersEvent.Unselected.ShowFilters)

            // Now in Selecting with available filters
            val selectingState = awaitLastSequentialItem() as SpaceFiltersState.Selecting
            assertThat(selectingState.availableFilters).containsExactly(spaceFilter1, spaceFilter2).inOrder()
        }
    }

    @Test
    fun `present - selected filter is cleared when space is removed from available filters`() = runTest {
        val spaceFilter = aSpaceServiceFilter(displayName = "Work", roomId = RoomId("!work:example.com"))
        val otherSpaceFilter = aSpaceServiceFilter(displayName = "Personal", roomId = RoomId("!personal:example.com"))

        val spaceService = FakeSpaceService()
        val matrixClient = FakeMatrixClient(spaceService = spaceService)
        val sessionPreferencesStore = InMemorySessionPreferencesStore()
        val scheduler = testScheduler

        val presenter = createSpaceFiltersPresenter(
            matrixClient = matrixClient,
            sessionPreferencesStore = sessionPreferencesStore,
        )
        presenter.test {
            // Emit filters first
            spaceService.emitSpaceFilters(listOf(spaceFilter, otherSpaceFilter))

            // Go to Selecting
            val unselectedState = awaitLastSequentialItem() as SpaceFiltersState.Unselected
            unselectedState.eventSink(SpaceFiltersEvent.Unselected.ShowFilters)

            // Select the filter
            val selectingState = awaitLastSequentialItem() as SpaceFiltersState.Selecting
            selectingState.eventSink(SpaceFiltersEvent.Selecting.SelectFilter(spaceFilter))

            // Verify in Selected state
            val selectedState = awaitLastSequentialItem() as SpaceFiltersState.Selected
            assertThat(selectedState.selectedFilter).isEqualTo(spaceFilter)

            // Remove the selected space from available filters (but keep other spaces)
            spaceService.emitSpaceFilters(listOf(otherSpaceFilter))

            // Should auto-transition to Unselected
            val finalState = awaitLastSequentialItem()
            assertThat(finalState).isInstanceOf(SpaceFiltersState.Unselected::class.java)
            scheduler.runCurrent()
            assertThat(sessionPreferencesStore.getSelectedSpaceFilterId().first()).isNull()
        }
    }

    @Test
    fun `present - selected filter stays in sync when available filters update`() = runTest {
        val originalFilter = aSpaceServiceFilter(
            displayName = "Work",
            roomId = RoomId("!work:example.com"),
            descendants = listOf(RoomId("!room1:example.com"))
        )
        val updatedFilter = aSpaceServiceFilter(
            displayName = "Work",
            roomId = RoomId("!work:example.com"),
            descendants = listOf(RoomId("!room1:example.com"), RoomId("!room2:example.com"))
        )

        val spaceService = FakeSpaceService()
        val matrixClient = FakeMatrixClient(spaceService = spaceService)

        val presenter = createSpaceFiltersPresenter(
            matrixClient = matrixClient,
        )
        presenter.test {
            // Emit initial space filters
            spaceService.emitSpaceFilters(listOf(originalFilter))

            // Start in Unselected
            val unselectedState = awaitLastSequentialItem() as SpaceFiltersState.Unselected
            unselectedState.eventSink(SpaceFiltersEvent.Unselected.ShowFilters)

            // Now in Selecting
            val selectingState = awaitLastSequentialItem() as SpaceFiltersState.Selecting
            selectingState.eventSink(SpaceFiltersEvent.Selecting.SelectFilter(originalFilter))

            // Now in Selected
            val selectedState = awaitLastSequentialItem() as SpaceFiltersState.Selected
            assertThat(selectedState.selectedFilter.descendants).hasSize(1)

            // Emit updated space filters
            spaceService.emitSpaceFilters(listOf(updatedFilter))

            // Selected filter should be updated
            val updatedSelectedState = awaitLastSequentialItem() as SpaceFiltersState.Selected
            assertThat(updatedSelectedState.selectedFilter.descendants).hasSize(2)
        }
    }

    @Test
    fun `present - selecting a filter persists the selected space id`() = runTest {
        val spaceFilter = aSpaceServiceFilter(displayName = "WhatsApp", roomId = RoomId("!whatsapp:example.com"))
        val spaceService = FakeSpaceService()
        val sessionPreferencesStore = InMemorySessionPreferencesStore()
        val scheduler = testScheduler

        val presenter = createSpaceFiltersPresenter(
            matrixClient = FakeMatrixClient(spaceService = spaceService),
            sessionPreferencesStore = sessionPreferencesStore,
        )
        presenter.test {
            spaceService.emitSpaceFilters(listOf(spaceFilter))

            val unselectedState = awaitLastSequentialItem() as SpaceFiltersState.Unselected
            unselectedState.eventSink(SpaceFiltersEvent.Unselected.ShowFilters)

            val selectingState = awaitLastSequentialItem() as SpaceFiltersState.Selecting
            selectingState.eventSink(SpaceFiltersEvent.Selecting.SelectFilter(spaceFilter))

            val selectedState = awaitLastSequentialItem() as SpaceFiltersState.Selected
            assertThat(selectedState.selectedFilter).isEqualTo(spaceFilter)
            scheduler.runCurrent()
            assertThat(sessionPreferencesStore.getSelectedSpaceFilterId().first()).isEqualTo(spaceFilter.spaceRoom.roomId)
        }
    }

    @Test
    fun `present - clearing the selection clears the persisted space id`() = runTest {
        val spaceFilter = aSpaceServiceFilter(displayName = "WhatsApp", roomId = RoomId("!whatsapp:example.com"))
        val spaceService = FakeSpaceService()
        val sessionPreferencesStore = InMemorySessionPreferencesStore(selectedSpaceFilterId = spaceFilter.spaceRoom.roomId)
        val scheduler = testScheduler

        val presenter = createSpaceFiltersPresenter(
            matrixClient = FakeMatrixClient(spaceService = spaceService),
            sessionPreferencesStore = sessionPreferencesStore,
        )
        presenter.test {
            spaceService.emitSpaceFilters(listOf(spaceFilter))

            val selectedState = awaitLastSequentialItem() as SpaceFiltersState.Selected
            selectedState.eventSink(SpaceFiltersEvent.Selected.ClearSelection)

            val finalState = awaitLastSequentialItem()
            assertThat(finalState).isInstanceOf(SpaceFiltersState.Unselected::class.java)
            scheduler.runCurrent()
            assertThat(sessionPreferencesStore.getSelectedSpaceFilterId().first()).isNull()
        }
    }

    @Test
    fun `present - restores the persisted space filter on start`() = runTest {
        val spaceFilter = aSpaceServiceFilter(displayName = "WhatsApp", roomId = RoomId("!whatsapp:example.com"))
        val spaceService = FakeSpaceService()
        val sessionPreferencesStore = InMemorySessionPreferencesStore(selectedSpaceFilterId = spaceFilter.spaceRoom.roomId)

        val presenter = createSpaceFiltersPresenter(
            matrixClient = FakeMatrixClient(spaceService = spaceService),
            sessionPreferencesStore = sessionPreferencesStore,
        )
        presenter.test {
            spaceService.emitSpaceFilters(listOf(spaceFilter))

            val state = awaitLastSequentialItem()
            assertThat(state).isInstanceOf(SpaceFiltersState.Selected::class.java)
            assertThat((state as SpaceFiltersState.Selected).selectedFilter).isEqualTo(spaceFilter)
        }
    }

    @Test
    fun `present - selection is restored when the presenter is recreated`() = runTest {
        val spaceFilter = aSpaceServiceFilter(displayName = "WhatsApp", roomId = RoomId("!whatsapp:example.com"))
        val spaceService = FakeSpaceService()
        val sessionPreferencesStore = InMemorySessionPreferencesStore()
        val matrixClient = FakeMatrixClient(spaceService = spaceService)
        val scheduler = testScheduler

        createSpaceFiltersPresenter(
            matrixClient = matrixClient,
            sessionPreferencesStore = sessionPreferencesStore,
        ).test {
            spaceService.emitSpaceFilters(listOf(spaceFilter))

            val unselectedState = awaitLastSequentialItem() as SpaceFiltersState.Unselected
            unselectedState.eventSink(SpaceFiltersEvent.Unselected.ShowFilters)

            val selectingState = awaitLastSequentialItem() as SpaceFiltersState.Selecting
            selectingState.eventSink(SpaceFiltersEvent.Selecting.SelectFilter(spaceFilter))

            val selectedState = awaitLastSequentialItem() as SpaceFiltersState.Selected
            assertThat(selectedState.selectedFilter).isEqualTo(spaceFilter)
            scheduler.runCurrent()
        }

        // Simulate an app restart: a new presenter reads the selection persisted by the previous one.
        createSpaceFiltersPresenter(
            matrixClient = matrixClient,
            sessionPreferencesStore = sessionPreferencesStore,
        ).test {
            spaceService.emitSpaceFilters(listOf(spaceFilter))

            val state = awaitLastSequentialItem()
            assertThat(state).isInstanceOf(SpaceFiltersState.Selected::class.java)
            assertThat((state as SpaceFiltersState.Selected).selectedFilter).isEqualTo(spaceFilter)
        }
    }

    @Test
    fun `present - persisted filter is restored when it appears in a later emission of the filters`() = runTest {
        val persistedFilter = aSpaceServiceFilter(displayName = "WhatsApp", roomId = RoomId("!whatsapp:example.com"))
        val otherSpaceFilter = aSpaceServiceFilter(displayName = "Other", roomId = RoomId("!other:example.com"))
        val spaceService = FakeSpaceService()
        val sessionPreferencesStore = InMemorySessionPreferencesStore(
            selectedSpaceFilterId = persistedFilter.spaceRoom.roomId,
        )

        val presenter = createSpaceFiltersPresenter(
            matrixClient = FakeMatrixClient(spaceService = spaceService),
            sessionPreferencesStore = sessionPreferencesStore,
        )
        presenter.test {
            // First emission does not contain the persisted space yet.
            spaceService.emitSpaceFilters(listOf(otherSpaceFilter))
            val intermediateState = awaitLastSequentialItem()
            assertThat(intermediateState).isInstanceOf(SpaceFiltersState.Unselected::class.java)

            // The persisted space is part of a later emission, it should then be restored.
            spaceService.emitSpaceFilters(listOf(otherSpaceFilter, persistedFilter))
            val finalState = awaitLastSequentialItem()
            assertThat(finalState).isInstanceOf(SpaceFiltersState.Selected::class.java)
            assertThat((finalState as SpaceFiltersState.Selected).selectedFilter).isEqualTo(persistedFilter)
        }
    }

    private fun CoroutineScope.createSpaceFiltersPresenter(
        matrixClient: FakeMatrixClient = FakeMatrixClient(),
        sessionPreferencesStore: InMemorySessionPreferencesStore = InMemorySessionPreferencesStore(),
    ): SpaceFiltersPresenter {
        return SpaceFiltersPresenter(
            matrixClient = matrixClient,
            sessionPreferencesStore = sessionPreferencesStore,
            sessionCoroutineScope = this,
        )
    }
}
