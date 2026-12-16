/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.push.impl.notifications

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.SingleIn
import io.element.android.features.call.api.CallData
import io.element.android.features.call.api.ElementCallEntryPoint
import io.element.android.libraries.featureflag.api.FeatureFlagService
import io.element.android.libraries.featureflag.api.FeatureFlags
import io.element.android.libraries.matrix.api.MatrixClientProvider
import io.element.android.libraries.matrix.api.core.SessionId
import io.element.android.libraries.matrix.api.notification.CallIntent
import io.element.android.libraries.matrix.api.notification.NotificationContent
import io.element.android.libraries.matrix.api.notification.NotificationData
import io.element.android.libraries.matrix.api.notification.SyncNotificationObserver
import io.element.android.libraries.push.api.GetCurrentPushProvider
import io.element.android.libraries.push.impl.notifications.channels.NotificationChannels
import io.element.android.libraries.push.impl.notifications.model.NotifiableRingingCallEvent
import io.element.android.libraries.push.impl.notifications.model.ResolvedPushEvent
import io.element.android.libraries.push.impl.push.OnNotifiableEventReceived
import io.element.android.libraries.push.impl.push.OnRedactedEventReceived
import timber.log.Timber

@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
class DefaultSyncNotificationObserver(
    private val matrixClientProvider: MatrixClientProvider,
    private val notificationDataToEventMapper: NotificationDataToEventMapper,
    private val featureFlagService: FeatureFlagService,
    private val onNotifiableEventReceived: OnNotifiableEventReceived,
    private val onRedactedEventReceived: OnRedactedEventReceived,
    private val elementCallEntryPoint: ElementCallEntryPoint,
    private val notificationChannels: NotificationChannels,
    private val pushProvider: GetCurrentPushProvider,
) : SyncNotificationObserver {
    override suspend fun onSyncNotification(sessionId: SessionId, notificationData: List<NotificationData>) {
        val pushProvider = pushProvider.getCurrentPushProvider(sessionId)

        if (pushProvider != "BackgroundSync") {
            // The other events of this session are received through its push provider: only use the sync to apply the edits
            // to the messages already displayed, the edits of messages which are not displayed are ignored when rendering.
            applyEditsToExistingNotifications(notificationData.filter { it.replacesEvent != null })
            return
        }

        val client = matrixClientProvider.getOrRestore(sessionId).getOrNull() ?: return
        val isThreadsEnabled = featureFlagService.isFeatureEnabled(FeatureFlags.Threads)

        val (allNotifications, redactedEvents) = notificationData.partition { it.content !is NotificationContent.MessageLike.RoomRedaction }

        for (redactedEvent in redactedEvents) {
            val resolvedRedaction = notificationDataToEventMapper.map(redactedEvent, client, isThreadsEnabled).getOrNull()
            if (resolvedRedaction is ResolvedPushEvent.Redaction) {
                onRedactedEventReceived.onRedactedEventsReceived(listOf(resolvedRedaction))
            }
        }

        val (ringingCallEvents, otherNotifications) = allNotifications.partition {
            it.content is NotificationContent.MessageLike.RtcNotification
        }

        for (ringingCallEvent in ringingCallEvents) {
            val resolvedRingingCallEvent = notificationDataToEventMapper.map(ringingCallEvent, client, isThreadsEnabled).getOrNull()
            if (resolvedRingingCallEvent is ResolvedPushEvent.Event && resolvedRingingCallEvent.notifiableEvent is NotifiableRingingCallEvent) {
                handleRingingCallEvent(resolvedRingingCallEvent.notifiableEvent)
            }
        }

        val notifiableEvents = otherNotifications.mapNotNull {
            (notificationDataToEventMapper.map(it, client, isThreadsEnabled).getOrNull() as? ResolvedPushEvent.Event)?.notifiableEvent
        }

        if (notifiableEvents.isEmpty()) return

        val ids = notifiableEvents.joinToString(", ") { it.eventId.value }
        Timber.d("onSyncNotification: sessionId=$sessionId, notifiableEvents=[$ids]")
        onNotifiableEventReceived.onNotifiableEventsReceived(notifiableEvents)
    }

    private suspend fun applyEditsToExistingNotifications(editedEvents: List<NotificationData>) {
        if (editedEvents.isEmpty()) return

        val client = matrixClientProvider.getOrRestore(editedEvents.first().sessionId).getOrNull() ?: return
        val isThreadsEnabled = featureFlagService.isFeatureEnabled(FeatureFlags.Threads)

        for (editedEvent in editedEvents) {
            val resolvedEditedEvent = notificationDataToEventMapper.map(editedEvent, client, isThreadsEnabled).getOrNull()
            if (resolvedEditedEvent is ResolvedPushEvent.Event) {
                onNotifiableEventReceived.onNotifiableEventsReceived(listOf(resolvedEditedEvent.notifiableEvent))
            }
        }
    }

    private suspend fun handleRingingCallEvent(notifiableEvent: NotifiableRingingCallEvent) {
        Timber.i("## handleInternal() : Incoming call.")
        elementCallEntryPoint.handleIncomingCall(
            callData = CallData(
                sessionId = notifiableEvent.sessionId,
                roomId = notifiableEvent.roomId,
                isAudioCall = notifiableEvent.callIntent == CallIntent.AUDIO
            ),
            eventId = notifiableEvent.eventId,
            senderId = notifiableEvent.senderId,
            roomName = notifiableEvent.roomName,
            senderName = notifiableEvent.senderDisambiguatedDisplayName,
            avatarUrl = notifiableEvent.roomAvatarUrl,
            timestamp = notifiableEvent.timestamp,
            expirationTimestamp = notifiableEvent.expirationTimestamp,
            notificationChannelId = notificationChannels.getChannelForIncomingCall(ring = true),
            textContent = notifiableEvent.description,
        )
    }
}
