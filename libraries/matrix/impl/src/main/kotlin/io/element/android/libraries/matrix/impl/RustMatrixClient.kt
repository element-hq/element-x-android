/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.impl

import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import io.element.android.libraries.androidutils.file.getSizeOfFiles
import io.element.android.libraries.core.bool.orFalse
import io.element.android.libraries.core.coroutine.CoroutineDispatchers
import io.element.android.libraries.core.direct.DirectRoute
import io.element.android.libraries.core.coroutine.childScope
import io.element.android.libraries.core.data.bytes
import io.element.android.libraries.core.data.tryOrNull
import io.element.android.libraries.core.extensions.mapFailure
import io.element.android.libraries.core.extensions.runCatchingExceptions
import io.element.android.libraries.di.annotations.AppCoroutineScope
import io.element.android.libraries.featureflag.api.FeatureFlagService
import io.element.android.libraries.featureflag.api.FeatureFlags
import io.element.android.libraries.matrix.api.HomeserverCapabilitiesProvider
import io.element.android.libraries.matrix.api.MatrixClient
import io.element.android.libraries.matrix.api.analytics.SdkStoreSizes
import io.element.android.libraries.matrix.api.core.DeviceId
import io.element.android.libraries.matrix.api.core.EventId
import io.element.android.libraries.matrix.api.core.RoomAlias
import io.element.android.libraries.matrix.api.core.RoomId
import io.element.android.libraries.matrix.api.core.RoomIdOrAlias
import io.element.android.libraries.matrix.api.core.UserId
import io.element.android.libraries.matrix.api.createroom.CreateRoomParameters
import io.element.android.libraries.matrix.api.createroom.RoomPreset
import io.element.android.libraries.matrix.api.linknewdevice.LinkDesktopHandler
import io.element.android.libraries.matrix.api.linknewdevice.LinkMobileHandler
import io.element.android.libraries.matrix.api.media.MatrixMediaLoader
import io.element.android.libraries.matrix.api.media.MediaSource
import io.element.android.libraries.matrix.api.oauth.AccountManagementAction
import io.element.android.libraries.matrix.api.paths.SessionPaths
import io.element.android.libraries.matrix.api.room.BaseRoom
import io.element.android.libraries.matrix.api.room.CurrentUserMembership
import io.element.android.libraries.matrix.api.room.JoinedRoom
import io.element.android.libraries.matrix.api.room.NotJoinedRoom
import io.element.android.libraries.matrix.api.room.RoomInfo
import io.element.android.libraries.matrix.api.room.RoomMember
import io.element.android.libraries.matrix.api.room.RoomMembershipObserver
import io.element.android.libraries.matrix.api.room.alias.ResolvedRoomAlias
import io.element.android.libraries.matrix.api.room.history.RoomHistoryVisibility
import io.element.android.libraries.matrix.api.room.join.JoinRule
import io.element.android.libraries.matrix.api.roomdirectory.RoomVisibility
import io.element.android.libraries.matrix.api.roomlist.RoomListService
import io.element.android.libraries.matrix.api.scanner.ContentScanner
import io.element.android.libraries.matrix.api.search.SearchBackfillStrategy
import io.element.android.libraries.matrix.api.spaces.SpaceService
import io.element.android.libraries.matrix.api.sync.SyncState
import io.element.android.libraries.matrix.api.user.MatrixSearchUserResults
import io.element.android.libraries.matrix.api.user.MatrixUser
import io.element.android.libraries.matrix.api.user.UserStatus
import io.element.android.libraries.matrix.impl.encryption.RustEncryptionService
import io.element.android.libraries.matrix.impl.exception.mapClientException
import io.element.android.libraries.matrix.impl.linknewdevice.RustLinkDesktopHandler
import io.element.android.libraries.matrix.impl.linknewdevice.RustLinkMobileHandler
import io.element.android.libraries.matrix.impl.linknewdevice.RustQrCodeDataParser
import io.element.android.libraries.matrix.impl.media.RustMediaLoader
import io.element.android.libraries.matrix.impl.media.RustMediaPreviewService
import io.element.android.libraries.matrix.impl.notification.RustNotificationService
import io.element.android.libraries.matrix.impl.notificationsettings.RustNotificationSettingsService
import io.element.android.libraries.matrix.impl.oauth.toRustAction
import io.element.android.libraries.matrix.impl.pushers.RustPushersService
import io.element.android.libraries.matrix.impl.room.GetRoomResult
import io.element.android.libraries.matrix.impl.room.NotJoinedRustRoom
import io.element.android.libraries.matrix.impl.room.RoomContentForwarder
import io.element.android.libraries.matrix.impl.room.RoomInfoMapper
import io.element.android.libraries.matrix.impl.room.RoomSyncSubscriber
import io.element.android.libraries.matrix.impl.room.RustRoomFactory
import io.element.android.libraries.matrix.impl.room.TimelineEventFilterFactory
import io.element.android.libraries.matrix.impl.room.history.map
import io.element.android.libraries.matrix.impl.room.join.map
import io.element.android.libraries.matrix.impl.room.location.map
import io.element.android.libraries.matrix.impl.room.preview.RoomPreviewInfoMapper
import io.element.android.libraries.matrix.impl.roomdirectory.RustRoomDirectoryService
import io.element.android.libraries.matrix.impl.roomdirectory.map
import io.element.android.libraries.matrix.impl.roomlist.RoomListFactory
import io.element.android.libraries.matrix.impl.roomlist.RustRoomListService
import io.element.android.libraries.matrix.impl.roomlist.roomOrNull
import io.element.android.libraries.matrix.impl.search.RustMessageSearchService
import io.element.android.libraries.matrix.impl.search.RustSearchBackfillService
import io.element.android.libraries.matrix.impl.spaces.RustSpaceService
import io.element.android.libraries.matrix.impl.sync.RustSyncService
import io.element.android.libraries.matrix.impl.user.UserSearchResultMapper
import io.element.android.libraries.matrix.impl.user.into
import io.element.android.libraries.matrix.impl.user.map
import io.element.android.libraries.matrix.impl.util.cancelAndDestroy
import io.element.android.libraries.matrix.impl.util.mxCallbackFlow
import io.element.android.libraries.matrix.impl.verification.RustSessionVerificationService
import io.element.android.libraries.matrix.impl.workmanager.PerformDatabaseVacuumRequestBuilder
import io.element.android.libraries.sessionstorage.api.SessionStore
import io.element.android.libraries.workmanager.api.WorkManagerRequestType
import io.element.android.libraries.workmanager.api.WorkManagerScheduler
import io.element.android.services.analytics.api.AnalyticsService
import io.element.android.services.toolbox.api.systemclock.SystemClock
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.matrix.rustcomponents.sdk.BeaconInfoListener
import org.matrix.rustcomponents.sdk.BeaconInfoUpdate
import org.matrix.rustcomponents.sdk.Client
import org.matrix.rustcomponents.sdk.ClientException
import org.matrix.rustcomponents.sdk.IgnoredUsersListener
import org.matrix.rustcomponents.sdk.Membership
import org.matrix.rustcomponents.sdk.NotificationProcessSetup
import org.matrix.rustcomponents.sdk.PowerLevels
import org.matrix.rustcomponents.sdk.ProfileListener
import org.matrix.rustcomponents.sdk.RoomInfoListener
import org.matrix.rustcomponents.sdk.SendQueueRoomErrorListener
import org.matrix.rustcomponents.sdk.TaskHandle
import org.matrix.rustcomponents.sdk.TotalUnreadNotificationsListener
import org.matrix.rustcomponents.sdk.UserProfile
import org.matrix.rustcomponents.sdk.use
import timber.log.Timber
import java.io.File
import java.util.Optional
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.io.encoding.Base64
import kotlin.jvm.optionals.getOrNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaDuration
import org.matrix.rustcomponents.sdk.CreateRoomParameters as RustCreateRoomParameters
import org.matrix.rustcomponents.sdk.RoomPreset as RustRoomPreset
import org.matrix.rustcomponents.sdk.SyncService as ClientSyncService

// Same value as AVATAR_THUMBNAIL_SIZE_IN_PIXEL in the matrixmedia module
private const val AVATAR_THUMBNAIL_SIZE_IN_PIXEL = 240L

@Suppress("LargeClass")
@AssistedInject
class RustMatrixClient(
    @Assisted override val sessionPaths: SessionPaths,
    @Assisted val innerClient: Client,
    @Assisted private val innerSyncService: ClientSyncService,
    @Assisted baseCacheDirectory: File,
    @Assisted override val contentScanner: ContentScanner?,
    @Assisted override val isMessageSearchAvailable: Boolean,
    @Assisted private val sessionDelegate: RustClientSessionDelegate,
    private val sessionStore: SessionStore,
    @AppCoroutineScope appCoroutineScope: CoroutineScope,
    dispatchers: CoroutineDispatchers,
    clock: SystemClock,
    timelineEventFilterFactory: TimelineEventFilterFactory,
    private val featureFlagService: FeatureFlagService,
    analyticsService: AnalyticsService,
    private val workManagerScheduler: WorkManagerScheduler,
    searchBackfillServiceFactory: RustSearchBackfillService.Factory,
) : MatrixClient {
    @AssistedFactory
    interface Factory {
        fun create(
            sessionPaths: SessionPaths,
            innerClient: Client,
            innerSyncService: ClientSyncService,
            baseCacheDirectory: File,
            contentScanner: ContentScanner?,
            isMessageSearchAvailable: Boolean,
            sessionDelegate: RustClientSessionDelegate,
        ): RustMatrixClient
    }
    override val sessionId: UserId = UserId(innerClient.userId())
    override val deviceId: DeviceId = DeviceId(innerClient.deviceId())
    override val server: String? = innerClient.server()
    override val homeserverUrl: String = innerClient.homeserver()
    override val sessionCoroutineScope = appCoroutineScope.childScope(dispatchers.main, "Session-$sessionId")
    private val sessionDispatcher = dispatchers.io.limitedParallelism(64)

    private val innerRoomListService = innerSyncService.roomListService()

    // TODO refactor this and `innerNotificationClient` to be behind a suspend function instead
    private val innerSpaceService = runBlocking { innerClient.spaceService() }

    override val roomMembershipObserver = RoomMembershipObserver()

    override val syncService = RustSyncService(
        inner = innerSyncService,
        dispatcher = sessionDispatcher,
        sessionCoroutineScope = sessionCoroutineScope
    )
    override val pushersService = RustPushersService(
        client = innerClient,
        dispatchers = dispatchers,
    )
    private val notificationProcessSetup = NotificationProcessSetup.SingleProcess(innerSyncService)
    private val innerNotificationClient = runBlocking { innerClient.notificationClient(notificationProcessSetup) }
    override val notificationService = RustNotificationService(sessionId, innerNotificationClient, dispatchers, clock)
    override val notificationSettingsService = RustNotificationSettingsService(innerClient, sessionCoroutineScope, dispatchers)
    override val encryptionService = RustEncryptionService(
        client = innerClient,
        syncService = syncService,
        sessionCoroutineScope = sessionCoroutineScope,
        dispatchers = dispatchers,
    )

    override val roomDirectoryService = RustRoomDirectoryService(
        client = innerClient,
        sessionDispatcher = sessionDispatcher,
    )

    override val messageSearchService = RustMessageSearchService(
        client = innerClient,
        sessionDispatcher = sessionDispatcher,
    )

    private val roomSyncSubscriber: RoomSyncSubscriber = RoomSyncSubscriber(innerRoomListService, dispatchers)

    override val roomListService: RoomListService = RustRoomListService(
        innerRoomListService = innerRoomListService,
        sessionCoroutineScope = sessionCoroutineScope,
        sessionDispatcher = sessionDispatcher,
        roomListFactory = RoomListFactory(
            innerRoomListService = innerRoomListService,
            analyticsService = analyticsService,
        ),
        roomSyncSubscriber = roomSyncSubscriber,
    )

    override val spaceService: SpaceService = RustSpaceService(
        innerSpaceService = innerSpaceService,
        roomMembershipObserver = roomMembershipObserver,
        sessionCoroutineScope = sessionCoroutineScope,
        sessionDispatcher = sessionDispatcher,
        analyticsService = analyticsService,
    )

    override val ownBeaconInfoUpdates = mxCallbackFlow {
        val listener = object : BeaconInfoListener {
            override fun onUpdate(update: BeaconInfoUpdate) {
                trySend(update.map())
            }
        }
        innerClient.subscribeToOwnBeaconInfoUpdates(listener)
    }

    override val sessionVerificationService = RustSessionVerificationService(
        client = innerClient,
        isSyncServiceReady = syncService.syncState.map { it == SyncState.Running },
        sessionCoroutineScope = sessionCoroutineScope,
        sessionDispatcher = sessionDispatcher,
    )

    private val roomInfoMapper = RoomInfoMapper()

    private val roomFactory = RustRoomFactory(
        roomListService = roomListService,
        innerRoomListService = innerRoomListService,
        sessionId = sessionId,
        deviceId = deviceId,
        notificationSettingsService = notificationSettingsService,
        sessionCoroutineScope = sessionCoroutineScope,
        dispatchers = dispatchers,
        systemClock = clock,
        roomContentForwarder = RoomContentForwarder(innerRoomListService),
        roomSyncSubscriber = roomSyncSubscriber,
        timelineEventFilterFactory = timelineEventFilterFactory,
        roomMembershipObserver = roomMembershipObserver,
        roomInfoMapper = roomInfoMapper,
        featureFlagService = featureFlagService,
        analyticsService = analyticsService,
    )

    override val matrixMediaLoader: MatrixMediaLoader = RustMediaLoader(
        baseCacheDirectory = baseCacheDirectory,
        dispatchers = dispatchers,
        innerClient = innerClient,
    )

    override val mediaPreviewService = RustMediaPreviewService(
        sessionCoroutineScope = sessionCoroutineScope,
        innerClient = innerClient,
        sessionDispatcher = sessionDispatcher,
    )

    private var clientDelegateTaskHandle: TaskHandle? = innerClient.setDelegate(sessionDelegate)

    private val homeserverCapabilitiesLazy = lazy {
        RustHomeserverCapabilitiesProvider(innerClient.homeserverCapabilities(), sessionDispatcher)
    }
    override val homeserverCapabilities: HomeserverCapabilitiesProvider by homeserverCapabilitiesLazy

    override val searchBackfillService = searchBackfillServiceFactory.create(innerClient)

    private val _userProfile: MutableStateFlow<MatrixUser> = MutableStateFlow(
        MatrixUser(
            userId = sessionId,
            displayName = null,
            avatarUrl = null,
        )
    )

    override val userProfile: StateFlow<MatrixUser> = _userProfile

    private var ownProfileTaskHandle: TaskHandle? = null

    private val ownProfileListener = object : ProfileListener {
        override fun onUpdate(profile: UserProfile) {
            val matrixUser = profile.map()
            _userProfile.tryEmit(matrixUser)
            sessionCoroutineScope.launch(sessionDispatcher) {
                storeUserProfile(matrixUser)
            }
        }
    }

    private val _ignoredUsersFlow = MutableStateFlow<ImmutableList<UserId>>(persistentListOf())
    override val ignoredUsersFlow: StateFlow<ImmutableList<UserId>> = _ignoredUsersFlow.asStateFlow()

    // Subscribe before fetching the ignored users from the server: the SDK immediately emits its in-memory value, which is
    // empty until the account data is received by the sync, so it must not override the value fetched from the server.
    private val ignoredUsersTaskHandle: TaskHandle = innerClient.subscribeToIgnoredUsers(object : IgnoredUsersListener {
        override fun call(ignoredUserIds: List<String>) {
            _ignoredUsersFlow.value = ignoredUserIds.map(::UserId).toImmutableList()
        }
    })

    private val _isShuttingDown = AtomicBoolean(false)
    override val isShuttingDown: Boolean
        get() = _isShuttingDown.get()

    override val totalUnreadCountFlow: StateFlow<Long> =
        mxCallbackFlow {
            val listener = object : TotalUnreadNotificationsListener {
                override fun onUpdate(count: ULong) {
                    trySend(count.toLong())
                }
            }
            innerClient.observeTotalUnreadNotifications(listener, 100.milliseconds.toJavaDuration())
        }.stateIn(
            scope = sessionCoroutineScope,
            started = SharingStarted.WhileSubscribed(),
            initialValue = runCatchingExceptions { innerClient.totalUnreadNotifications().toLong() }.getOrDefault(0L),
        )

    init {
        // Make sure the session delegate has a reference to the client to be able to logout on auth error
        sessionDelegate.bindClient(this)

        // Invisible chats have no server to catch a device up: each device tells the others what it holds,
        // publishes its key packages and (once it has the recovery key) takes up the account's saved rooms.
        sessionCoroutineScope.launch(sessionDispatcher) {
            while (true) {
                runCatchingExceptions { innerClient.photonResync() }
                    .onFailure { Timber.w(it, "Invisible chats resync failed") }
                delay(60.seconds)
            }
        }

        // Who answers directly (iroh) right now, and which events came that way, for the UI to mark.
        DirectRoute.arrived = { eventId -> runCatchingExceptions { innerClient.photonArrivedDirect(eventId) }.getOrDefault(false) }
        sessionCoroutineScope.launch(sessionDispatcher) {
            while (true) {
                runCatchingExceptions { DirectRoute.reachable.value = innerClient.photonDirectReachable().toSet() }
                delay(5.seconds)
            }
        }

        // Where the messages this device sent in invisible chats have got to, for the UI to show.
        DirectRoute.serverName = sessionId.domainName.orEmpty()
        DirectRoute.delivery = { eventId ->
            runCatchingExceptions { innerClient.photonDelivery(eventId) }.getOrNull()
                ?.let { DirectRoute.Delivery(direct = it.direct, server = it.server, relayed = it.relayed, pending = it.pending) }
        }
        sessionCoroutineScope.launch(sessionDispatcher) {
            while (true) {
                runCatchingExceptions { DirectRoute.deliveryVersion.value = innerClient.photonDeliveryVersion().toLong() }
                delay(1.seconds)
            }
        }

        // The SDK does not restore the ignored users list from its store at startup, and the sync will usually not send
        // the account data again if it has not changed, so the list would stay empty. Fetch it from the server instead.
        // This can be removed once https://github.com/matrix-org/matrix-rust-sdk/issues/7299 is fixed.
        sessionCoroutineScope.launch(sessionDispatcher) {
            refreshIgnoredUsers()
        }

        sessionCoroutineScope.launch {
            // Start notification settings
            notificationSettingsService.start()
            // Setup user profile logic
            setupUserProfile()
        }

        // Schedule regular database vacuuming to ensure DB performance remains optimal
        scheduleDatabaseVacuum()

        // Schedule background search backfill if needed
        scheduleBackgroundSearchBackfill()
    }

    private suspend fun setupUserProfile() {
        // Subscribing to own profile updates only requires the Profiles sliding sync extension,
        // not the full user status capability (which also needs the status profile field to be settable).
        val supported = isProfilesSlidingSyncExtensionSupported().getOrDefault(false)
        if (supported) {
            // No need to seed the data here, it's already stored by the sdk.
            ownProfileTaskHandle = innerClient.subscribeToOwnProfile(ownProfileListener)
        } else {
            // Seed from the session store so cold-start UI has something to render before the network fetch.
            sessionStore.getSession(sessionId.value)?.let { sessionData ->
                _userProfile.emit(
                    MatrixUser(
                        userId = sessionId,
                        displayName = sessionData.userDisplayName,
                        avatarUrl = sessionData.userAvatarUrl,
                    )
                )
            }
            getUserProfile()
        }
    }

    override fun userIdServerName(): String {
        return runCatchingExceptions {
            innerClient.userIdServerName()
        }
            .onFailure {
                Timber.w(it, "Failed to get userIdServerName")
            }
            .getOrNull()
            ?: sessionId.value.substringAfter(":")
    }

    override suspend fun getRoom(roomId: RoomId): BaseRoom? = withContext(sessionDispatcher) {
        roomFactory.getBaseRoom(roomId)
    }

    override suspend fun getJoinedRoom(roomId: RoomId): JoinedRoom? = withContext(sessionDispatcher) {
        (roomFactory.getJoinedRoomOrPreview(roomId, emptyList()) as? GetRoomResult.Joined)?.joinedRoom
    }

    /**
     * Wait for the room to be available in the client with the correct membership for the current user.
     * @param roomId the room id to wait for
     * @param timeout the timeout to wait for the room to be available
     * @param currentUserMembership the membership to wait for
     * @throws TimeoutCancellationException if the room is not available after the timeout
     */
    private suspend fun awaitRoom(
        roomId: RoomId,
        timeout: Duration,
        currentUserMembership: CurrentUserMembership,
    ): RoomInfo {
        return withTimeout(timeout) {
            getRoomInfoFlow(roomId)
                .mapNotNull { roomInfo -> roomInfo.getOrNull() }
                .first { info -> info.currentUserMembership == currentUserMembership }
                // Ensure that the room is ready
                .also { innerClient.awaitRoomRemoteEcho(roomId.value).destroy() }
        }
    }

    override suspend fun findDM(userId: UserId): Result<RoomId?> = withContext(sessionDispatcher) {
        runCatchingExceptions {
            innerClient.getDmRoom(userId.value)?.use { RoomId(it.id()) }
        }
    }

    override suspend fun getJoinedRoomIds(): Result<Set<RoomId>> = withContext(sessionDispatcher) {
        runCatchingExceptions {
            innerClient.rooms()
                .filter { it.membership() == Membership.JOINED }
                .map { RoomId(it.id()) }
                .toSet()
        }
    }

    override suspend fun hasEncryptedRooms(): Result<Boolean> = withContext(sessionDispatcher) {
        runCatchingExceptions {
            innerClient.hasEncryptedRooms(5.seconds.toJavaDuration())
        }.onFailure {
            Timber.e(it, "Failed to check whether the user has encrypted rooms")
        }
    }

    override suspend fun ignoreUser(userId: UserId): Result<Unit> = withContext(sessionDispatcher) {
        runCatchingExceptions {
            innerClient.ignoreUser(userId.value)
        }
    }

    override suspend fun unignoreUser(userId: UserId): Result<Unit> = withContext(sessionDispatcher) {
        runCatchingExceptions {
            innerClient.unignoreUser(userId.value)
        }
    }

    private suspend fun refreshIgnoredUsers() {
        runCatchingExceptions {
            innerClient.ignoredUsers()
        }.onSuccess { ignoredUserIds ->
            _ignoredUsersFlow.value = ignoredUserIds.map(::UserId).toImmutableList()
        }.onFailure {
            Timber.w(it, "Failed to fetch the ignored users")
        }
    }

    override suspend fun createRoom(createRoomParams: CreateRoomParameters): Result<RoomId> = withContext(sessionDispatcher) {
        runCatchingExceptions {
            if (createRoomParams.isInvisible) {
                // Nothing to wait for: the room is made on this device, not by the server.
                return@runCatchingExceptions RoomId(innerClient.photonCreateRoom(createRoomParams.name))
            }
            val hasPublicAccess = createRoomParams.preset == RoomPreset.PUBLIC_CHAT || createRoomParams.joinRuleOverride == JoinRule.Public
            val powerLevels = defaultRoomCreationPowerLevels(isSpace = createRoomParams.isSpace, isPublic = hasPublicAccess)

            val rustParams = RustCreateRoomParameters(
                name = createRoomParams.name,
                topic = createRoomParams.topic,
                isEncrypted = createRoomParams.isEncrypted,
                isDirect = createRoomParams.isDirect,
                visibility = createRoomParams.visibility.map(),
                preset = when (createRoomParams.preset) {
                    RoomPreset.PRIVATE_CHAT -> RustRoomPreset.PRIVATE_CHAT
                    RoomPreset.TRUSTED_PRIVATE_CHAT -> RustRoomPreset.TRUSTED_PRIVATE_CHAT
                    RoomPreset.PUBLIC_CHAT -> RustRoomPreset.PUBLIC_CHAT
                },
                invite = createRoomParams.invite?.map { it.value },
                avatar = createRoomParams.avatar,
                powerLevelContentOverride = powerLevels.copy(
                    invite = if (createRoomParams.joinRuleOverride == JoinRule.Knock) {
                        // override the invite power level so it's the same as kick.
                        RoomMember.Role.Moderator.powerLevel.toInt()
                    } else {
                        powerLevels.invite
                    }
                ),
                joinRuleOverride = createRoomParams.joinRuleOverride?.map(),
                historyVisibilityOverride = createRoomParams.historyVisibilityOverride?.map(),
                canonicalAlias = createRoomParams.roomAliasName.getOrNull(),
                isSpace = createRoomParams.isSpace,
            )
            val roomId = RoomId(innerClient.createRoom(rustParams))
            // Wait to receive the room back from the sync but do not returns failure if it fails.
            try {
                awaitRoom(roomId, 30.seconds, CurrentUserMembership.JOINED)
            } catch (e: Exception) {
                Timber.e(e, "Timeout waiting for the room to be available in the room list")
            }
            roomId
        }
    }

    override suspend fun createDM(userId: UserId, isEncrypted: Boolean): Result<RoomId> {
        val createRoomParams = CreateRoomParameters(
            name = null,
            isEncrypted = isEncrypted,
            isDirect = true,
            visibility = RoomVisibility.Private,
            preset = RoomPreset.TRUSTED_PRIVATE_CHAT,
            historyVisibilityOverride = RoomHistoryVisibility.Invited,
            invite = listOf(userId),
        )
        return createRoom(createRoomParams)
    }

    override suspend fun getProfile(userId: UserId): Result<MatrixUser> = withContext(sessionDispatcher) {
        runCatchingExceptions {
            innerClient.getProfile(userId.value).map()
        }
    }

    override suspend fun getUserProfile(): Result<MatrixUser> = getProfile(sessionId)
        .onSuccess { matrixUser ->
            // Also update our session storage
            _userProfile.emit(matrixUser)
            storeUserProfile(matrixUser)
        }

    /**
     * Store the user profile in the session storage, including a base64 encoded thumbnail of the avatar,
     * so that the avatar can be rendered without having to use this client.
     */
    private suspend fun storeUserProfile(matrixUser: MatrixUser) = withContext(sessionDispatcher) {
        val avatarUrl = matrixUser.avatarUrl
        val storedSession = sessionStore.getSession(sessionId.value)
        val avatarData = when {
            avatarUrl == null -> null
            // Avatar has not changed, no need to download it again
            avatarUrl == storedSession?.userAvatarUrl && storedSession.userAvatarData != null -> storedSession.userAvatarData
            else -> matrixMediaLoader.loadMediaThumbnail(
                source = MediaSource(avatarUrl),
                width = AVATAR_THUMBNAIL_SIZE_IN_PIXEL,
                height = AVATAR_THUMBNAIL_SIZE_IN_PIXEL,
            )
                .map { Base64.encode(it) }
                .onFailure { Timber.w(it, "Unable to load the avatar thumbnail of the user") }
                .getOrNull()
        }
        sessionStore.updateUserProfile(
            sessionId = sessionId.value,
            displayName = matrixUser.displayName,
            avatarUrl = avatarUrl,
            avatarData = avatarData,
        )
    }

    override suspend fun searchUsers(searchTerm: String, limit: Long): Result<MatrixSearchUserResults> =
        withContext(sessionDispatcher) {
            runCatchingExceptions {
                UserSearchResultMapper.map(innerClient.searchUsers(searchTerm, limit.toULong()))
            }
        }

    override suspend fun setDisplayName(displayName: String): Result<Unit> =
        withContext(sessionDispatcher) {
            runCatchingExceptions { innerClient.setDisplayName(displayName) }
        }

    override suspend fun uploadAvatar(mimeType: String, data: ByteArray): Result<Unit> =
        withContext(sessionDispatcher) {
            runCatchingExceptions { innerClient.uploadAvatar(mimeType, data) }
        }

    override suspend fun removeAvatar(): Result<Unit> =
        withContext(sessionDispatcher) {
            runCatchingExceptions { innerClient.removeAvatar() }
        }

    override suspend fun setUserStatus(status: UserStatus): Result<Unit> = withContext(sessionDispatcher) {
        runCatchingExceptions {
            innerClient.setUserStatus(status.into())
        }.onSuccess {
            // The subscription pushes the update on supported servers; only refresh manually as a fallback.
            if (ownProfileTaskHandle == null) getUserProfile()
        }
    }

    override suspend fun clearUserStatus(): Result<Unit> = withContext(sessionDispatcher) {
        runCatchingExceptions {
            innerClient.clearUserStatus()
        }.onSuccess {
            // The subscription pushes the update on supported servers; only refresh manually as a fallback.
            if (ownProfileTaskHandle == null) getUserProfile()
        }
    }

    override suspend fun isUserStatusSupported(): Result<Boolean> = withContext(sessionDispatcher) {
        runCatchingExceptions {
            innerClient.isUserStatusSupported()
        }
    }

    override suspend fun isProfilesSlidingSyncExtensionSupported(): Result<Boolean> = withContext(sessionDispatcher) {
        runCatchingExceptions {
            innerClient.isProfilesSlidingSyncExtensionSupported()
        }
    }

    override fun enableAutomaticCallStatus(enabled: Boolean) {
        innerClient.enableAutomaticCallStatus(enabled)
    }

    private val directRoute = sessionCoroutineScope.async(sessionDispatcher, start = CoroutineStart.LAZY) {
        runCatchingExceptions { innerClient.photonConnectDirect(relay = false) }
            .onFailure { Timber.e(it, "Failed opening the direct route") }
    }

    override suspend fun setP2pDiscoverable(enabled: Boolean) = withContext(sessionDispatcher) {
        directRoute.await()
        Timber.i("P2P discoverable: $enabled")
        innerClient.photonSetDirectDiscoverable(enabled)
        Unit
    }

    override suspend fun joinRoom(roomId: RoomId): Result<RoomInfo?> = withContext(sessionDispatcher) {
        runCatchingExceptions {
            innerClient.joinRoomById(roomId.value).destroy()
            try {
                awaitRoom(roomId, 10.seconds, CurrentUserMembership.JOINED)
            } catch (e: Exception) {
                Timber.e(e, "Timeout waiting for the room to be available in the room list")
                null
            }
        }
    }.mapFailure { it.mapClientException() }

    override suspend fun joinRoomByIdOrAlias(roomIdOrAlias: RoomIdOrAlias, serverNames: List<String>): Result<RoomInfo?> = withContext(sessionDispatcher) {
        runCatchingExceptions {
            val roomId = innerClient.joinRoomByIdOrAlias(
                roomIdOrAlias = roomIdOrAlias.identifier,
                serverNames = serverNames,
            ).use {
                RoomId(it.id())
            }
            try {
                awaitRoom(roomId, 10.seconds, CurrentUserMembership.JOINED)
            } catch (e: Exception) {
                Timber.e(e, "Timeout waiting for the room to be available in the room list")
                null
            }
        }.mapFailure { it.mapClientException() }
    }

    override suspend fun knockRoom(roomIdOrAlias: RoomIdOrAlias, message: String, serverNames: List<String>): Result<RoomInfo?> = withContext(
        sessionDispatcher
    ) {
        runCatchingExceptions {
            val roomId = innerClient.knock(roomIdOrAlias.identifier, message, serverNames).use {
                RoomId(it.id())
            }
            try {
                awaitRoom(roomId, 10.seconds, CurrentUserMembership.KNOCKED)
            } catch (e: Exception) {
                Timber.e(e, "Timeout waiting for the room to be available in the room list")
                null
            }
        }.mapFailure { it.mapClientException() }
    }

    override suspend fun trackRecentlyVisitedRoom(roomId: RoomId): Result<Unit> = withContext(sessionDispatcher) {
        runCatchingExceptions {
            innerClient.trackRecentlyVisitedRoom(roomId.value)
        }
    }

    override suspend fun getRecentlyVisitedRooms(): Result<List<RoomId>> = withContext(sessionDispatcher) {
        runCatchingExceptions {
            innerClient.getRecentlyVisitedRooms().map(::RoomId)
        }
    }

    override suspend fun resolveRoomAlias(roomAlias: RoomAlias): Result<Optional<ResolvedRoomAlias>> = withContext(sessionDispatcher) {
        runCatchingExceptions {
            val result = innerClient.resolveRoomAlias(roomAlias.value)?.let {
                ResolvedRoomAlias(
                    roomId = RoomId(it.roomId),
                    servers = it.servers,
                )
            }
            Optional.ofNullable(result)
        }
    }

    override suspend fun getRoomPreview(roomIdOrAlias: RoomIdOrAlias, serverNames: List<String>): Result<NotJoinedRoom> = withContext(sessionDispatcher) {
        runCatchingExceptions {
            when (roomIdOrAlias) {
                is RoomIdOrAlias.Alias -> {
                    val roomId = innerClient.resolveRoomAlias(roomIdOrAlias.roomAlias.value)?.roomId?.let { RoomId(it) }

                    var room = (roomId?.let { roomFactory.getJoinedRoomOrPreview(it, serverNames) } as? GetRoomResult.NotJoined)?.notJoinedRoom
                    if (room == null) {
                        val preview = innerClient.getRoomPreviewFromRoomAlias(roomIdOrAlias.roomAlias.value)
                        room = NotJoinedRustRoom(sessionId, null, RoomPreviewInfoMapper.map(preview.info()), sessionDispatcher)
                    }
                    room
                }
                is RoomIdOrAlias.Id -> {
                    var room = (roomFactory.getJoinedRoomOrPreview(roomIdOrAlias.roomId, serverNames) as? GetRoomResult.NotJoined)?.notJoinedRoom

                    if (room == null) {
                        val preview = innerClient.getRoomPreviewFromRoomId(roomIdOrAlias.roomId.value, serverNames)
                        room = NotJoinedRustRoom(sessionId, null, RoomPreviewInfoMapper.map(preview.info()), sessionDispatcher)
                    }
                    room
                }
            }
        }.mapFailure { it.mapClientException() }
    }

    override suspend fun destroy() {
        innerNotificationClient.close()

        roomFactory.destroy()
        syncService.destroy()
        notificationSettingsService.destroy()
        notificationProcessSetup.destroy()

        sessionCoroutineScope.cancel()
        clientDelegateTaskHandle?.cancelAndDestroy()
        ownProfileTaskHandle?.cancelAndDestroy()
        ignoredUsersTaskHandle.cancelAndDestroy()
        searchBackfillService.cancelSearchBackfill()
        sessionVerificationService.destroy()

        sessionDelegate.clearCurrentClient()
        innerRoomListService.close()
        innerSpaceService.close()
        notificationService.close()
        encryptionService.close()
        if (homeserverCapabilitiesLazy.isInitialized()) {
            homeserverCapabilitiesLazy.value.close()
        }
        innerClient.close()
    }

    override suspend fun getCacheSize(): Long {
        return getCacheSize(includeCryptoDb = false)
    }

    override suspend fun getDatabaseSizes(): Result<SdkStoreSizes> = withContext(sessionDispatcher) {
        runCatchingExceptions {
            innerClient.getStoreSizes().run {
                SdkStoreSizes(
                    stateStore = stateStore?.bytes,
                    eventCacheStore = eventCacheStore?.bytes,
                    mediaStore = mediaStore?.bytes,
                    cryptoStore = cryptoStore?.bytes,
                    searchIndex = searchIndex?.bytes,
                )
            }
        }
    }

    override suspend fun clearCache() {
        withContext(sessionDispatcher) {
            _isShuttingDown.set(true)
            innerClient.clearCaches(innerSyncService)
            destroy()
        }
    }

    override suspend fun logout(userInitiated: Boolean, ignoreSdkError: Boolean) {
        _isShuttingDown.set(true)
        // Remove current delegate so we don't receive an auth error
        clientDelegateTaskHandle?.cancelAndDestroy()
        clientDelegateTaskHandle = null
        // The session scope is only torn down once we know the logout will go ahead,
        // so the session is still fully usable if the logout request fails.
        @Suppress("SuspendFunSwallowedCancellation")
        withContext(sessionDispatcher) {
            if (userInitiated) {
                // Stop the sync first so it doesn't race the invalidation of the access token
                syncService.stopSync()
                try {
                    innerClient.logout()
                } catch (e: CancellationException) {
                    withContext(NonCancellable) { restoreSessionAfterFailedShutdown() }
                    throw e
                } catch (failure: Throwable) {
                    if (ignoreSdkError) {
                        Timber.e(failure, "Fail to call logout on HS. Still delete local files.")
                    } else {
                        Timber.e(failure, "Fail to call logout on HS.")
                        restoreSessionAfterFailedShutdown()
                        throw failure
                    }
                }
            }
            sessionCoroutineScope.cancel()
            syncService.stopSync()
            destroy()

            deleteSessionDirectory()
            if (userInitiated) {
                sessionStore.removeSession(sessionId.value)
            }
        }
    }

    /**
     * Restores the session after a failed logout or account deactivation, which removed the delegate and stopped the sync.
     */
    private suspend fun restoreSessionAfterFailedShutdown() {
        // Restore the delegate so we keep receiving auth errors, then mark the session as usable again
        clientDelegateTaskHandle = innerClient.setDelegate(sessionDelegate)
        _isShuttingDown.set(false)
        // Restart the sync stopped before the request. This also lets the SyncOrchestrator, which ignored any state
        // change while the client was shutting down, evaluate the new state and stop the sync again if the app is not active.
        syncService.startSync()
    }

    override fun canDeactivateAccount(): Boolean {
        return runCatchingExceptions {
            innerClient.canDeactivateAccount()
        }
            .getOrNull()
            .orFalse()
    }

    override suspend fun deactivateAccount(password: String, eraseData: Boolean): Result<Unit> = withContext(sessionDispatcher) {
        _isShuttingDown.set(true)

        Timber.w("Deactivating account")
        // Remove current delegate so we don't receive an auth error
        clientDelegateTaskHandle?.cancelAndDestroy()
        clientDelegateTaskHandle = null
        // Stop the sync first so it doesn't race the invalidation of the access token
        syncService.stopSync()

        @Suppress("SuspendFunSwallowedCancellation")
        val deactivationResult = try {
            runCatchingExceptions {
                innerClient.deactivateAccount(
                    password = password,
                    eraseData = eraseData,
                )
            }
        } catch (e: CancellationException) {
            withContext(NonCancellable) { restoreSessionAfterFailedShutdown() }
            throw e
        }
        deactivationResult.fold(
            onSuccess = {
                // The account is gone, so the session can't be restored even if the cleanup fails
                runCatchingExceptions {
                    destroy()
                    deleteSessionDirectory()
                    sessionStore.removeSession(sessionId.value)
                }.onFailure { exception ->
                    Timber.e(exception, "Failed to clean up the session after deactivating the account")
                }
            },
            onFailure = {
                Timber.e(it, "Failed to deactivate account")
                restoreSessionAfterFailedShutdown()
                Result.failure(it)
            },
        )
    }

    override suspend fun getAccountManagementUrl(action: AccountManagementAction?): Result<String?> = withContext(sessionDispatcher) {
        val rustAction = action?.toRustAction()
        runCatchingExceptions {
            innerClient.accountUrl(rustAction)
        }
    }

    override suspend fun uploadMedia(mimeType: String, data: ByteArray): Result<String> = withContext(sessionDispatcher) {
        runCatchingExceptions {
            innerClient.uploadMedia(mimeType, data, progressWatcher = null)
        }
    }

    override suspend fun getRoomInfo(roomId: RoomId): Result<RoomInfo?> = withContext(sessionDispatcher) {
        runCatchingExceptions {
            innerRoomListService.roomOrNull(roomId)?.use { room ->
                roomInfoMapper.map(room.roomInfo())
            }
        }
    }

    override fun getRoomInfoFlow(roomId: RoomId): Flow<Optional<RoomInfo>> {
        return mxCallbackFlow {
            val roomNotFound = innerRoomListService.roomOrNull(roomId).use { it == null }
            if (roomNotFound) {
                channel.send(Optional.empty())
            }
            innerClient.subscribeToRoomInfo(roomId.value, object : RoomInfoListener {
                override fun call(roomInfo: org.matrix.rustcomponents.sdk.RoomInfo) {
                    val mappedRoomInfo = roomInfoMapper.map(roomInfo)
                    channel.trySend(Optional.of(mappedRoomInfo))
                }
            })
        }.distinctUntilChanged()
    }

    override suspend fun setAllSendQueuesEnabled(enabled: Boolean) {
        withContext(sessionDispatcher) {
            Timber.i("setAllSendQueuesEnabled($enabled)")
            tryOrNull {
                innerClient.enableAllSendQueues(enabled)
            }
        }
    }

    override fun sendQueueDisabledFlow(): Flow<RoomId> = mxCallbackFlow {
        innerClient.subscribeToSendQueueStatus(object : SendQueueRoomErrorListener {
            override fun onError(roomId: String, error: ClientException) {
                Timber.e(error, "Send queue error for room $roomId")
                trySend(RoomId(roomId))
            }
        })
    }.buffer(Channel.UNLIMITED)

    override suspend fun canReportRoom(): Boolean = withContext(sessionDispatcher) {
        runCatchingExceptions {
            innerClient.isReportRoomApiSupported()
        }.getOrDefault(false)
    }

    override suspend fun isLivekitRtcSupported(): Boolean = withContext(sessionDispatcher) {
        innerClient.isLivekitRtcSupported()
    }

    override suspend fun getMaxFileUploadSize(): Result<Long> = withContext(sessionDispatcher) {
        runCatchingExceptions { innerClient.getMaxMediaUploadSize().toLong() }
    }

    override suspend fun addRecentEmoji(emoji: String): Result<Unit> = withContext(sessionDispatcher) {
        runCatchingExceptions {
            innerClient.addRecentEmoji(emoji)
        }
    }

    override suspend fun getRecentEmojis(): Result<List<String>> = withContext(sessionDispatcher) {
        runCatchingExceptions {
            innerClient.getRecentEmojis().map { it.emoji }
        }
    }

    override suspend fun getAccountData(eventType: String): Result<String?> = withContext(sessionDispatcher) {
        runCatchingExceptions {
            innerClient.accountData(eventType)
        }
    }

    override suspend fun setAccountData(eventType: String, content: String): Result<Unit> = withContext(sessionDispatcher) {
        runCatchingExceptions {
            innerClient.setAccountData(eventType, content)
        }
    }

    override suspend fun canLinkNewDevice(): Result<Boolean> = withContext(sessionDispatcher) {
        runCatchingExceptions {
            innerClient.isLoginWithQrCodeSupported()
        }
    }

    override fun createLinkMobileHandler(): Result<LinkMobileHandler> {
        return runCatchingExceptions {
            val handler = innerClient.newGrantLoginWithQrCodeHandler()
            RustLinkMobileHandler(
                inner = handler,
                sessionCoroutineScope = sessionCoroutineScope,
                sessionDispatcher = sessionDispatcher,
            )
        }
    }

    override fun createLinkDesktopHandler(): Result<LinkDesktopHandler> {
        return runCatchingExceptions {
            val handler = innerClient.newGrantLoginWithQrCodeHandler()
            RustLinkDesktopHandler(
                inner = handler,
                sessionCoroutineScope = sessionCoroutineScope,
                sessionDispatcher = sessionDispatcher,
                qrCodeDataParser = RustQrCodeDataParser(),
            )
        }
    }

    override suspend fun markRoomAsFullyRead(roomId: RoomId, eventId: EventId): Result<Unit> = withContext(sessionDispatcher) {
        runCatchingExceptions {
            val room = innerClient.getRoom(roomId.value) ?: error("Could not fetch associated room")
            room.markAsFullyReadUnchecked(eventId.value)
        }
    }

    override suspend fun markAllRoomsAsRead(): Result<Unit> = withContext(sessionDispatcher) {
        runCatchingExceptions {
            innerClient.markAllRoomsAsRead()
        }
    }

    override suspend fun performDatabaseVacuum(): Result<Unit> = withContext(sessionDispatcher) {
        runCatchingExceptions {
            Timber.d("Performing database vacuuming for session $sessionId...")
            innerClient.optimizeStores()
        }
    }

    override suspend fun resetWellKnownConfig(): Result<Unit> = withContext(sessionDispatcher) {
        runCatchingExceptions {
            Timber.d("Resetting well-known config for session $sessionId")
            innerClient.resetWellKnown()
        }
    }

    private suspend fun getCacheSize(
        includeCryptoDb: Boolean = false,
    ): Long = withContext(sessionDispatcher) {
        val cacheSize = sessionPaths.cacheDirectory.getSizeOfFiles()
        if (includeCryptoDb) {
            cacheSize + sessionPaths.fileDirectory.getSizeOfFiles()
        } else {
            cacheSize + listOf(
                "matrix-sdk-state.sqlite3",
                "matrix-sdk-state.sqlite3-shm",
                "matrix-sdk-state.sqlite3-wal",
            ).map { fileName ->
                File(sessionPaths.fileDirectory, fileName)
            }.sumOf { file ->
                file.length()
            } +
                // The message search index. Like the state database above it lives in the file
                // directory and so survives a cache clear, but it can grow without bound and must
                // not be invisible in the storage figures. Returns 0 when the index is disabled.
                File(sessionPaths.fileDirectory, SEARCH_INDEX_DIRECTORY).getSizeOfFiles()
        }
    }

    private suspend fun deleteSessionDirectory() = withContext(sessionDispatcher) {
        // Delete all the files for this session
        sessionPaths.deleteRecursively()
    }

    private fun scheduleDatabaseVacuum() {
        // If there's already a periodic work request, do not schedule another one
        if (workManagerScheduler.hasPendingWork(sessionId, WorkManagerRequestType.DB_VACUUM)) return

        Timber.i("Scheduling periodic database vacuuming for session $sessionId")
        val request = PerformDatabaseVacuumRequestBuilder(sessionId)
        sessionCoroutineScope.launch { workManagerScheduler.submit(request) }
    }

    override fun totalUnreadCount(): Result<Long> = runCatchingExceptions {
        innerClient.totalUnreadNotifications().toLong()
    }

    private fun scheduleBackgroundSearchBackfill() {
        featureFlagService.isFeatureEnabledFlow(FeatureFlags.MessageSearch)
            .distinctUntilChanged()
            .onEach { isEnabled ->
                if (isEnabled) {
                    searchBackfillService.schedulePeriodicSearchBackfill(SearchBackfillStrategy.BACKGROUND)
                } else {
                    searchBackfillService.cancelPeriodicSearchBackfill()
                }
            }
            // Checking the pending work is a blocking call, do not do it on the main thread
            .flowOn(sessionDispatcher)
            .launchIn(sessionCoroutineScope)
    }
}

private fun defaultRoomCreationPowerLevels(isPublic: Boolean, isSpace: Boolean) = PowerLevels(
    usersDefault = null,
    // Only admins should be able to send events in general
    eventsDefault = if (isSpace) 100 else null,
    stateDefault = null,
    ban = null,
    kick = null,
    redact = null,
    invite = if (isPublic) 0 else 50,
    notifications = null,
    users = emptyMap(),
    events = if (!isSpace) {
        mapOf(
            "m.call.member" to 0,
            "org.matrix.msc3401.call.member" to 0,
        )
    } else {
        emptyMap()
    }
)
