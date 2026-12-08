/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.startchat.impl.joinbyaddress

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import com.google.common.truth.Truth.assertThat
import io.element.android.features.startchat.impl.FakeStartChatNavigator
import io.element.android.features.startchat.impl.StartChatNavigator
import io.element.android.libraries.matrix.api.MatrixClient
import io.element.android.libraries.matrix.api.core.RoomIdOrAlias
import io.element.android.libraries.matrix.api.room.alias.RoomAliasHelper
import io.element.android.libraries.matrix.test.FakeMatrixClient
import io.element.android.libraries.matrix.test.room.alias.FakeRoomAliasHelper
import io.element.android.tests.testutils.lambda.assert
import io.element.android.tests.testutils.lambda.lambdaRecorder
import io.element.android.tests.testutils.test
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.util.Optional

class JoinBaseRoomByAddressPresenterTest {
    @Test
    fun `present - initial state`() = runTest {
        val presenter = createJoinRoomByAddressPresenter()
        presenter.test {
            with(awaitItem()) {
                assertThat(address.text.toString()).isEmpty()
                assertThat(addressState).isEqualTo(RoomAddressState.Unknown)
            }
        }
    }

    @Test
    fun `present - invalid address`() = runTest {
        val presenter = createJoinRoomByAddressPresenter(
            roomAliasHelper = FakeRoomAliasHelper(
                isRoomAliasValidLambda = { false }
            )
        )
        presenter.test {
            with(awaitItem()) {
                address.setTextAndPlaceCursorAtEnd("invalid_address")
            }
            with(awaitItem()) {
                assertThat(address.text.toString()).isEqualTo("invalid_address")
                assertThat(addressState).isEqualTo(RoomAddressState.Unknown)
                eventSink(JoinRoomByAddressEvent.Continue)
            }
            // The address should be marked as invalid only after the user tries to continue
            with(awaitItem()) {
                assertThat(address.text.toString()).isEqualTo("invalid_address")
                assertThat(addressState).isEqualTo(RoomAddressState.Invalid)
            }
        }
    }

    @Test
    fun `present - invalid address - but room exists`() = runTest {
        val presenter = createJoinRoomByAddressPresenter(
            roomAliasHelper = FakeRoomAliasHelper(
                isRoomAliasValidLambda = {
                    // The SDK still return false, but we have a room for this alias
                    false
                }
            )
        )
        presenter.test {
            with(awaitItem()) {
                address.setTextAndPlaceCursorAtEnd("#ö:invalid.org")
            }
            with(awaitItem()) {
                assertThat(address.text.toString()).isEqualTo("#ö:invalid.org")
                assertThat(addressState).isEqualTo(RoomAddressState.Unknown)
                eventSink(JoinRoomByAddressEvent.Continue)
            }
            // The address should not be marked as valid
            with(awaitItem()) {
                assertThat(address.text.toString()).isEqualTo("#ö:invalid.org")
                assertThat(addressState).isEqualTo(RoomAddressState.Resolving)
            }
            with(awaitItem()) {
                assertThat(address.text.toString()).isEqualTo("#ö:invalid.org")
                assertThat(addressState).isInstanceOf(RoomAddressState.RoomFound::class.java)
            }
        }
    }

    @Test
    fun `present - invalid address - room does not exist`() = runTest {
        val presenter = createJoinRoomByAddressPresenter(
            roomAliasHelper = FakeRoomAliasHelper(
                isRoomAliasValidLambda = {
                    // The SDK return false
                    false
                }
            ),
            matrixClient = FakeMatrixClient(
                resolveRoomAliasResult = {
                    Result.success(Optional.empty())
                }
            )
        )
        presenter.test {
            with(awaitItem()) {
                address.setTextAndPlaceCursorAtEnd("#ö:invalid.org")
            }
            with(awaitItem()) {
                assertThat(address.text.toString()).isEqualTo("#ö:invalid.org")
                assertThat(addressState).isEqualTo(RoomAddressState.Unknown)
                eventSink(JoinRoomByAddressEvent.Continue)
            }
            // The address should not be marked as valid
            with(awaitItem()) {
                assertThat(address.text.toString()).isEqualTo("#ö:invalid.org")
                assertThat(addressState).isEqualTo(RoomAddressState.Resolving)
            }
            with(awaitItem()) {
                assertThat(address.text.toString()).isEqualTo("#ö:invalid.org")
                assertThat(addressState).isEqualTo(RoomAddressState.Invalid)
            }
        }
    }

    @Test
    fun `present - invalid address - failure to resolve the room`() = runTest {
        val presenter = createJoinRoomByAddressPresenter(
            roomAliasHelper = FakeRoomAliasHelper(
                isRoomAliasValidLambda = {
                    // The SDK still return false, but we have a room for this alias
                    false
                }
            ),
            matrixClient = FakeMatrixClient(
                resolveRoomAliasResult = { Result.failure(RuntimeException()) }
            )
        )
        presenter.test {
            with(awaitItem()) {
                address.setTextAndPlaceCursorAtEnd("#ö:invalid.org")
            }
            with(awaitItem()) {
                assertThat(address.text.toString()).isEqualTo("#ö:invalid.org")
                assertThat(addressState).isEqualTo(RoomAddressState.Unknown)
                eventSink(JoinRoomByAddressEvent.Continue)
            }
            // The address should not be marked as valid
            with(awaitItem()) {
                assertThat(address.text.toString()).isEqualTo("#ö:invalid.org")
                assertThat(addressState).isEqualTo(RoomAddressState.Resolving)
            }
            with(awaitItem()) {
                assertThat(address.text.toString()).isEqualTo("#ö:invalid.org")
                assertThat(addressState).isEqualTo(RoomAddressState.Invalid)
            }
        }
    }

    @Test
    fun `present - room found`() = runTest {
        val openRoomLambda = lambdaRecorder<RoomIdOrAlias, List<String>, Unit> { _, _ -> }
        val dismissJoinRoomByAddressLambda = lambdaRecorder<Unit> { }
        val navigator = FakeStartChatNavigator(
            openRoomLambda = openRoomLambda,
            dismissJoinRoomByAddressLambda = dismissJoinRoomByAddressLambda
        )
        val presenter = createJoinRoomByAddressPresenter(navigator = navigator)
        presenter.test {
            with(awaitItem()) {
                address.setTextAndPlaceCursorAtEnd("#room_found:matrix.org")
            }
            with(awaitItem()) {
                assertThat(address.text.toString()).isEqualTo("#room_found:matrix.org")
                assertThat(addressState).isEqualTo(RoomAddressState.Unknown)
            }
            with(awaitItem()) {
                assertThat(address.text.toString()).isEqualTo("#room_found:matrix.org")
                assertThat(addressState).isInstanceOf(RoomAddressState.RoomFound::class.java)
                eventSink(JoinRoomByAddressEvent.Continue)
            }
            assert(openRoomLambda).isCalledOnce()
            assert(dismissJoinRoomByAddressLambda).isCalledOnce()
        }
    }

    @Test
    fun `present - room not found`() = runTest {
        val presenter = createJoinRoomByAddressPresenter(
            matrixClient = FakeMatrixClient(
                resolveRoomAliasResult = { Result.failure(RuntimeException()) }
            )
        )
        presenter.test {
            with(awaitItem()) {
                address.setTextAndPlaceCursorAtEnd("#room_not_found:matrix.org")
            }
            with(awaitItem()) {
                assertThat(address.text.toString()).isEqualTo("#room_not_found:matrix.org")
                assertThat(addressState).isEqualTo(RoomAddressState.Unknown)
                eventSink(JoinRoomByAddressEvent.Continue)
            }
            with(awaitItem()) {
                assertThat(address.text.toString()).isEqualTo("#room_not_found:matrix.org")
                assertThat(addressState).isEqualTo(RoomAddressState.Resolving)
            }
            with(awaitItem()) {
                assertThat(address.text.toString()).isEqualTo("#room_not_found:matrix.org")
                assertThat(addressState).isEqualTo(RoomAddressState.RoomNotFound)
            }
        }
    }

    @Test
    fun `present - dismiss`() = runTest {
        val dismissJoinRoomByAddressLambda = lambdaRecorder<Unit> { }
        val navigator = FakeStartChatNavigator(
            dismissJoinRoomByAddressLambda = dismissJoinRoomByAddressLambda
        )
        val presenter = createJoinRoomByAddressPresenter(navigator = navigator)
        presenter.test {
            with(awaitItem()) {
                eventSink(JoinRoomByAddressEvent.Dismiss)
            }
            assert(dismissJoinRoomByAddressLambda).isCalledOnce()
        }
    }

    private fun createJoinRoomByAddressPresenter(
        navigator: StartChatNavigator = FakeStartChatNavigator(),
        matrixClient: MatrixClient = FakeMatrixClient(),
        roomAliasHelper: RoomAliasHelper = FakeRoomAliasHelper(),
    ): JoinRoomByAddressPresenter {
        return JoinRoomByAddressPresenter(
            navigator = navigator,
            client = matrixClient,
            roomAliasHelper = roomAliasHelper,
        )
    }
}
