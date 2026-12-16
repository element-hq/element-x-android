/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.createroom.impl.configureroom

import android.net.Uri
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.core.net.toUri
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import im.vector.app.features.analytics.plan.CreatedRoom
import io.element.android.features.enterprise.api.SessionEnterpriseService
import io.element.android.libraries.androidutils.file.OutgoingFiles
import io.element.android.libraries.androidutils.file.TemporaryUriDeleter
import io.element.android.libraries.architecture.AsyncAction
import io.element.android.libraries.architecture.Presenter
import io.element.android.libraries.architecture.runCatchingUpdatingState
import io.element.android.libraries.core.mimetype.MimeTypes
import io.element.android.libraries.featureflag.api.FeatureFlagService
import io.element.android.libraries.featureflag.api.FeatureFlags
import io.element.android.libraries.matrix.api.MatrixClient
import io.element.android.libraries.matrix.api.core.RoomId
import io.element.android.libraries.matrix.api.createroom.CreateRoomParameters
import io.element.android.libraries.matrix.api.createroom.RoomPreset
import io.element.android.libraries.matrix.api.room.alias.RoomAliasHelper
import io.element.android.libraries.matrix.api.room.history.RoomHistoryVisibility
import io.element.android.libraries.matrix.api.room.join.JoinRule
import io.element.android.libraries.matrix.api.roomdirectory.RoomVisibility
import io.element.android.libraries.matrix.api.spaces.SpaceRoom
import io.element.android.libraries.matrix.ui.media.AvatarAction
import io.element.android.libraries.matrix.ui.room.address.RoomAddressValidity
import io.element.android.libraries.matrix.ui.room.address.RoomAddressValidityEffect
import io.element.android.libraries.mediapickers.api.PickerProvider
import io.element.android.libraries.mediaupload.api.MediaOptimizationConfigProvider
import io.element.android.libraries.mediaupload.api.MediaPreProcessor
import io.element.android.libraries.permissions.api.PermissionsEvent
import io.element.android.libraries.permissions.api.PermissionsPresenter
import io.element.android.services.analytics.api.AnalyticsService
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber
import kotlin.jvm.optionals.getOrDefault
import kotlin.jvm.optionals.getOrNull
import kotlin.time.Duration.Companion.seconds

@AssistedInject
class ConfigureRoomPresenter(
    @Assisted private val isSpace: Boolean,
    @Assisted private val initialParentSpaceId: RoomId?,
    private val dataStore: CreateRoomConfigStore,
    private val matrixClient: MatrixClient,
    private val mediaPickerProvider: PickerProvider,
    private val mediaPreProcessor: MediaPreProcessor,
    private val outgoingFiles: OutgoingFiles,
    private val temporaryUriDeleter: TemporaryUriDeleter,
    private val analyticsService: AnalyticsService,
    permissionsPresenterFactory: PermissionsPresenter.Factory,
    private val featureFlagService: FeatureFlagService,
    private val roomAliasHelper: RoomAliasHelper,
    private val mediaOptimizationConfigProvider: MediaOptimizationConfigProvider,
    private val sessionEnterpriseService: SessionEnterpriseService,
) : Presenter<ConfigureRoomState> {
    @AssistedFactory
    interface Factory {
        fun create(isSpace: Boolean, initialParentSpaceId: RoomId?): ConfigureRoomPresenter
    }

    private val cameraPermissionPresenter: PermissionsPresenter = permissionsPresenterFactory.create(android.Manifest.permission.CAMERA)
    private var pendingPermissionRequest = false

    @Composable
    override fun present(): ConfigureRoomState {
        val cameraPermissionState = cameraPermissionPresenter.present()
        val createRoomConfig by dataStore.getCreateRoomConfigFlow().collectAsState()
        val homeserverName = remember { matrixClient.userIdServerName() }
        val isKnockFeatureEnabled by remember {
            featureFlagService.isFeatureEnabledFlow(FeatureFlags.Knock)
        }.collectAsState(initial = false)
        val arePublicRoomsDisabled by produceState(false) {
            value = sessionEnterpriseService.arePublicRoomsDisabledByHomeserver()
        }
        val roomName = rememberTextFieldState(createRoomConfig.roomName.orEmpty())
        val topic = rememberTextFieldState(createRoomConfig.topic.orEmpty())
        val storeRoomAddress = createRoomConfig.visibilityState.roomAddress().getOrDefault("")
        val roomAddress = rememberTextFieldState(storeRoomAddress)
        // Push the user edits to the store, which is the source of truth for the creation config.
        // snapshotFlow always delivers the latest text, even if several edits happen between two compositions.
        // Only push actual changes, so that values set programmatically (auto-filled address) are not marked as edited.
        LaunchedEffect(Unit) {
            snapshotFlow { roomName.text.toString() }.collect { newRoomName ->
                if (newRoomName != currentConfig().roomName.orEmpty()) {
                    dataStore.setRoomName(newRoomName)
                }
            }
        }
        LaunchedEffect(Unit) {
            snapshotFlow { topic.text.toString() }.collect { newTopic ->
                if (newTopic != currentConfig().topic.orEmpty()) {
                    dataStore.setTopic(newTopic)
                }
            }
        }
        LaunchedEffect(Unit) {
            snapshotFlow { roomAddress.text.toString() }.collect { newRoomAddress ->
                if (newRoomAddress != currentConfig().visibilityState.roomAddress().getOrDefault("")) {
                    dataStore.setRoomAddress(newRoomAddress)
                }
            }
        }
        // The store derives the address from the room name until the user edits it: reflect the auto-filled value in the text field.
        // Addresses edited by the user are never written back, so that keystrokes cannot be overwritten. Lowercasing is done
        // by the text field's InputTransformation.
        LaunchedEffect(Unit) {
            dataStore.getCreateRoomConfigFlow()
                .map { (it.visibilityState as? RoomVisibilityState.Public)?.roomAddress }
                .distinctUntilChanged()
                .collect { address ->
                    if (address is RoomAddress.AutoFilled) {
                        roomAddress.setTextIfDifferent(address.value)
                    }
                }
        }
        val roomAddressValidity = remember {
            mutableStateOf<RoomAddressValidity>(RoomAddressValidity.Unknown)
        }

        val cameraPhotoPicker = mediaPickerProvider.registerCameraPhotoPicker(
            onResult = { uri -> if (uri != null) dataStore.setAvatarUri(uri = uri, cached = true) },
        )
        val galleryImagePicker = mediaPickerProvider.registerGalleryImagePicker(
            onResult = { uri -> if (uri != null) dataStore.setAvatarUri(uri = uri) }
        )

        val avatarActions by remember(createRoomConfig.avatarUri) {
            derivedStateOf {
                listOfNotNull(
                    AvatarAction.TakePhoto,
                    AvatarAction.ChoosePhoto,
                    AvatarAction.Remove.takeIf { createRoomConfig.avatarUri != null },
                ).toImmutableList()
            }
        }

        var spaces by remember { mutableStateOf<ImmutableList<SpaceRoom>>(persistentListOf()) }
        LaunchedEffect(Unit) {
            spaces = matrixClient.spaceService.editableSpaces().getOrElse { emptyList() }.toImmutableList()
            val parentSpace = spaces.find { it.roomId == initialParentSpaceId }
            if (parentSpace != null) {
                dataStore.setParentSpace(parentSpace = parentSpace, updateVisibility = true)
            }
        }

        LaunchedEffect(cameraPermissionState.permissionGranted) {
            if (cameraPermissionState.permissionGranted && pendingPermissionRequest) {
                pendingPermissionRequest = false
                cameraPhotoPicker.launch()
            }
        }

        RoomAddressValidityEffect(
            client = matrixClient,
            roomAliasHelper = roomAliasHelper,
            newRoomAddress = storeRoomAddress,
            knownRoomAddress = null,
        ) { newRoomAddressValidity ->
            roomAddressValidity.value = newRoomAddressValidity
        }

        val localCoroutineScope = rememberCoroutineScope()
        val createRoomAction: MutableState<AsyncAction<RoomId>> = remember { mutableStateOf(AsyncAction.Uninitialized) }

        // Calculate available join rules based:
        // 1. If we are creating a space.
        // 2. If it has a parent space.
        // 3. If knocking is enabled.
        // 4. If the homeserver forbids public rooms.
        val parentSpace = createRoomConfig.parentSpace
        val availableJoinRules = remember(parentSpace, isSpace, isKnockFeatureEnabled, arePublicRoomsDisabled) {
            when {
                isSpace && parentSpace != null -> TODO("Adding a space to a parent space is not supported yet! How did you get here?")
                parentSpace == null || parentSpace.joinRule == JoinRule.Public -> listOfNotNull(
                    JoinRuleItem.PublicVisibility.Public.takeIf { !arePublicRoomsDisabled },
                    JoinRuleItem.PublicVisibility.AskToJoin.takeIf { !isSpace && isKnockFeatureEnabled },
                    JoinRuleItem.PrivateVisibility.Private,
                ).toImmutableList()
                else -> listOfNotNull(
                    JoinRuleItem.PrivateVisibility.Restricted(parentSpace.roomId),
                    JoinRuleItem.PrivateVisibility.AskToJoinRestricted(parentSpace.roomId).takeIf { isKnockFeatureEnabled },
                    JoinRuleItem.PrivateVisibility.Private,
                ).toImmutableList()
            }
        }
        val currentJoinRule = createRoomConfig.visibilityState.joinRuleItem
        LaunchedEffect(availableJoinRules, currentJoinRule) {
            // Find matching rule by type (ignoring parentSpaceId parameter for Restricted types)
            val matchingRule = when (currentJoinRule) {
                is JoinRuleItem.PrivateVisibility.Restricted ->
                    availableJoinRules.filterIsInstance<JoinRuleItem.PrivateVisibility.Restricted>().firstOrNull()
                is JoinRuleItem.PrivateVisibility.AskToJoinRestricted ->
                    availableJoinRules.filterIsInstance<JoinRuleItem.PrivateVisibility.AskToJoinRestricted>().firstOrNull()
                JoinRuleItem.PrivateVisibility.Private,
                is JoinRuleItem.PublicVisibility -> availableJoinRules.find { it == currentJoinRule }
            }
            when {
                matchingRule == null -> {
                    // No matching type fallback to Private (always available)
                    dataStore.setJoinRule(JoinRuleItem.PrivateVisibility.Private)
                }
                matchingRule != currentJoinRule -> {
                    // Same type but different params (e.g., different parentSpaceId), update
                    dataStore.setJoinRule(matchingRule)
                }
            }
        }

        fun createRoom(config: CreateRoomConfig) {
            createRoomAction.value = AsyncAction.Uninitialized
            localCoroutineScope.createRoom(config, createRoomAction)
        }

        fun handleEvent(event: ConfigureRoomEvent) {
            when (event) {
                is ConfigureRoomEvent.JoinRuleChanged -> dataStore.setJoinRule(event.joinRuleItem)
                is ConfigureRoomEvent.CreateRoom -> createRoom(createRoomConfig)
                is ConfigureRoomEvent.HandleAvatarAction -> {
                    when (event.action) {
                        AvatarAction.ChoosePhoto -> galleryImagePicker.launch()
                        AvatarAction.TakePhoto -> if (cameraPermissionState.permissionGranted) {
                            cameraPhotoPicker.launch()
                        } else {
                            pendingPermissionRequest = true
                            cameraPermissionState.eventSink(PermissionsEvent.RequestPermissions)
                        }
                        AvatarAction.Remove -> dataStore.setAvatarUri(uri = null)
                    }
                }
                is ConfigureRoomEvent.SetParentSpace -> {
                    dataStore.setParentSpace(event.space, false)
                }
                is ConfigureRoomEvent.SetInvisible -> dataStore.setInvisible(event.isInvisible)
                ConfigureRoomEvent.CancelCreateRoom -> {
                    createRoomAction.value = AsyncAction.Uninitialized
                }
            }
        }

        return ConfigureRoomState(
            config = createRoomConfig,
            roomName = roomName,
            topic = topic,
            roomAddress = roomAddress,
            avatarActions = avatarActions,
            createRoomAction = createRoomAction.value,
            cameraPermissionState = cameraPermissionState,
            homeserverName = homeserverName,
            roomAddressValidity = roomAddressValidity.value,
            availableJoinRules = availableJoinRules,
            spaces = spaces,
            isSpace = isSpace,
            eventSink = ::handleEvent,
        )
    }

    private fun currentConfig(): CreateRoomConfig = dataStore.getCreateRoomConfigFlow().value

    private fun TextFieldState.setTextIfDifferent(value: String) {
        if (text.toString() != value) {
            setTextAndPlaceCursorAtEnd(value)
        }
    }

    private fun CoroutineScope.createRoom(
        config: CreateRoomConfig,
        createRoomAction: MutableState<AsyncAction<RoomId>>
    ) = launch {
        suspend create@{
            if (config.isInvisible) {
                // Topic, avatar, access and address belong to rooms on the server.
                val params = CreateRoomParameters(
                    name = config.roomName,
                    isEncrypted = true,
                    visibility = RoomVisibility.Private,
                    preset = RoomPreset.PRIVATE_CHAT,
                    isInvisible = true,
                )
                return@create matrixClient.createRoom(params)
                    .onSuccess { dataStore.clearCachedData() }
                    .getOrThrow()
            }
            val avatarUrl = config.avatarUri?.let { uploadAvatar(it.toUri()) }
            val params = when (config.visibilityState) {
                is RoomVisibilityState.Public -> {
                    CreateRoomParameters(
                        name = config.roomName,
                        topic = config.topic,
                        isEncrypted = false,
                        isDirect = false,
                        visibility = RoomVisibility.Public,
                        joinRuleOverride = config.visibilityState.joinRuleItem.toJoinRule()
                            // No need to specify the public join rule override, since the preset is already PUBLIC_CHAT
                            .takeIf { it != JoinRule.Public },
                        preset = RoomPreset.PUBLIC_CHAT,
                        invite = config.invites.map { it.userId },
                        avatar = avatarUrl,
                        roomAliasName = config.visibilityState.roomAddress(),
                        isSpace = isSpace,
                    )
                }
                is RoomVisibilityState.Private -> {
                    CreateRoomParameters(
                        name = config.roomName,
                        topic = config.topic,
                        isEncrypted = !sessionEnterpriseService.isEncryptionDisabledByHomeserver(),
                        isDirect = false,
                        visibility = RoomVisibility.Private,
                        historyVisibilityOverride = RoomHistoryVisibility.Invited,
                        joinRuleOverride = config.visibilityState.joinRuleItem.toJoinRule()
                            // No need to specify the Invite join rule override, since the preset is already PRIVATE_CHAT
                            .takeIf { it != JoinRule.Invite },
                        preset = RoomPreset.PRIVATE_CHAT,
                        invite = config.invites.map { it.userId },
                        avatar = avatarUrl,
                        isSpace = isSpace,
                    )
                }
            }
            val roomId = matrixClient.createRoom(params)
                .onFailure { failure ->
                    Timber.e(failure, "Failed to create room")
                }
                .onSuccess {
                    dataStore.clearCachedData()
                    analyticsService.capture(CreatedRoom(isDM = false, joinRule = config.visibilityState.joinRuleItem.toAnalyticsJoinRule()))
                }
                .getOrThrow()

            // Add the newly created room to the parent space too
            if (config.parentSpace != null) {
                Timber.d("Adding room $roomId to parent space ${config.parentSpace.roomId}")
                // Wait until we receive the power level info for the room, as it's needed to check if it can be added to a space
                // TODO create some SDK function that does this instead?
                withTimeoutOrNull(30.seconds) {
                    matrixClient.getRoomInfoFlow(roomId).first { it.getOrNull()?.roomPowerLevels != null }
                } ?: error("Did not receive created room power levels for room $roomId, needed for adding it to a space")

                matrixClient.spaceService.addChildToSpace(spaceId = config.parentSpace.roomId, childId = roomId).getOrThrow()
            }

            roomId
        }.runCatchingUpdatingState(createRoomAction)
            .onFailure { Timber.e(it, "Could not create room or add it to parent space ${config.parentSpace?.roomId}") }
    }

    private suspend fun uploadAvatar(avatarUri: Uri): String {
        val directory = outgoingFiles.newDirectory()
        return try {
            val preprocessed = mediaPreProcessor.process(
                uri = avatarUri,
                mimeType = MimeTypes.Jpeg,
                into = directory,
                mediaOptimizationConfig = mediaOptimizationConfigProvider.get(),
            ).getOrThrow()
            val byteArray = preprocessed.file.readBytes()
            matrixClient.uploadMedia(MimeTypes.Jpeg, byteArray).getOrThrow()
                // The picker made this one for us, so it is ours to clear away.
                .also { temporaryUriDeleter.delete(avatarUri) }
        } finally {
            directory.delete()
        }
    }
}
