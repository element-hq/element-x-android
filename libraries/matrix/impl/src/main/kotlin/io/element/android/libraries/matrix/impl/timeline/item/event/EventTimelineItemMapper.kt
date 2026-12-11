/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.impl.timeline.item.event

import io.element.android.libraries.matrix.api.core.DeviceId
import io.element.android.libraries.matrix.api.core.EventId
import io.element.android.libraries.matrix.api.core.TransactionId
import io.element.android.libraries.matrix.api.core.UserId
import io.element.android.libraries.matrix.api.timeline.item.TimelineItemDebugInfo
import io.element.android.libraries.matrix.api.timeline.item.event.EventReaction
import io.element.android.libraries.matrix.api.timeline.item.event.EventTimelineItem
import io.element.android.libraries.matrix.api.timeline.item.event.LocalEventSendState
import io.element.android.libraries.matrix.api.timeline.item.event.MessageShield
import io.element.android.libraries.matrix.api.timeline.item.event.ProfileDetails
import io.element.android.libraries.matrix.api.timeline.item.event.ReactionSender
import io.element.android.libraries.matrix.api.timeline.item.event.Receipt
import io.element.android.libraries.matrix.api.timeline.item.event.TimelineItemEventOrigin
import io.element.android.libraries.matrix.api.user.DisplayedStatus
import io.element.android.libraries.matrix.impl.core.RustSendHandle
import io.element.android.libraries.matrix.impl.user.from
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import org.matrix.rustcomponents.sdk.EventOrTransactionId
import org.matrix.rustcomponents.sdk.QueueWedgeError
import org.matrix.rustcomponents.sdk.Reaction
import org.matrix.rustcomponents.sdk.ShieldState
import uniffi.matrix_sdk_ui.TimelineEventShieldStateCode
import org.matrix.rustcomponents.sdk.EventSendState as RustEventSendState
import org.matrix.rustcomponents.sdk.EventTimelineItem as RustEventTimelineItem
import org.matrix.rustcomponents.sdk.EventTimelineItemDebugInfo as RustEventTimelineItemDebugInfo
import org.matrix.rustcomponents.sdk.ProfileDetails as RustProfileDetails
import org.matrix.rustcomponents.sdk.Receipt as RustReceipt
import uniffi.matrix_sdk_ui.EventItemOrigin as RustEventItemOrigin

class EventTimelineItemMapper(
    private val contentMapper: TimelineEventContentMapper = TimelineEventContentMapper(),
) {
    fun map(eventTimelineItem: RustEventTimelineItem): EventTimelineItem = eventTimelineItem.run {
        EventTimelineItem(
            eventId = eventOrTransactionId.eventId(),
            transactionId = eventOrTransactionId.transactionId(),
            isEditable = isEditable,
            canBeRepliedTo = canBeRepliedTo,
            isOwn = isOwn,
            isRemote = isRemote,
            localSendState = localSendState?.map(),
            editSendState = editSendState?.map(),
            redactionSendState = redactionSendState?.map(),
            redactionReason = redactionReason,
            reactions = reactions.map(),
            receipts = readReceipts.map(),
            sender = UserId(sender),
            senderProfile = senderProfile.map(),
            timestamp = timestamp.toLong(),
            content = contentMapper.map(content),
            origin = origin?.map(),
            timelineItemDebugInfoProvider = { lazyProvider.debugInfo().map() },
            messageShieldProvider = { strict -> lazyProvider.getShields(strict).map() },
            sendHandleProvider = { lazyProvider.getSendHandle()?.let(::RustSendHandle) },
            forwarder = forwarder?.let { UserId(it) },
            forwarderProfile = forwarderProfile?.map(),
        )
    }
}

fun RustProfileDetails.map(): ProfileDetails {
    return when (this) {
        RustProfileDetails.Pending -> ProfileDetails.Pending
        RustProfileDetails.Unavailable -> ProfileDetails.Unavailable
        is RustProfileDetails.Error -> ProfileDetails.Error(message)
        is RustProfileDetails.Ready -> ProfileDetails.Ready(
            displayName = displayName,
            displayNameAmbiguous = displayNameAmbiguous,
            avatarUrl = avatarUrl,
            displayedStatus = DisplayedStatus.from(status, call),
        )
    }
}

fun RustEventSendState?.map(): LocalEventSendState? {
    return when (this) {
        null -> null
        is RustEventSendState.NotSentYet -> {
            val mediaUploadProgress = this.progress
            if (mediaUploadProgress != null) {
                LocalEventSendState.Sending.MediaWithProgress(
                    index = mediaUploadProgress.index.toLong(),
                    progress = mediaUploadProgress.progress.current.toLong(),
                    total = mediaUploadProgress.progress.total.toLong(),
                )
            } else {
                LocalEventSendState.Sending.Event
            }
        }
        is RustEventSendState.SendingFailed -> {
            when (val queueWedgeError = error) {
                QueueWedgeError.CrossVerificationRequired -> {
                    // The current device is not cross-signed (or cross signing is not setup)
                    LocalEventSendState.Failed.SendingFromUnverifiedDevice(isRecoverable = isRecoverable)
                }
                is QueueWedgeError.IdentityViolations -> {
                    LocalEventSendState.Failed.VerifiedUserChangedIdentity(
                        users = queueWedgeError.users.map { UserId(it) },
                        isRecoverable = isRecoverable,
                    )
                }
                is QueueWedgeError.InsecureDevices -> {
                    LocalEventSendState.Failed.VerifiedUserHasUnsignedDevice(
                        devices = queueWedgeError.userDeviceMap.entries.associate { entry ->
                            UserId(entry.key) to entry.value.map { DeviceId(it) }
                        },
                        isRecoverable = isRecoverable,
                    )
                }
                is QueueWedgeError.GenericApiError -> {
                    LocalEventSendState.Failed.Unknown(error = queueWedgeError.msg, isRecoverable = isRecoverable)
                }
                is QueueWedgeError.InvalidMimeType -> {
                    LocalEventSendState.Failed.InvalidMimeType(mimeType = queueWedgeError.mimeType, isRecoverable = isRecoverable)
                }
                is QueueWedgeError.MissingMediaContent -> {
                    LocalEventSendState.Failed.MissingMediaContent(isRecoverable = isRecoverable)
                }
                is QueueWedgeError.ExpiredAccessToken -> {
                    // This will automatically recover, so map it to the sending state
                    LocalEventSendState.Sending.Event
                }
            }
        }
        is RustEventSendState.Sent -> LocalEventSendState.Sent(EventId(eventId))
    }
}

private fun List<Reaction>?.map(): ImmutableList<EventReaction> {
    return this?.map {
        EventReaction(
            key = it.key,
            senders = it.senders.map { sender ->
                ReactionSender(
                    senderId = UserId(sender.senderId),
                    timestamp = sender.timestamp.toLong(),
                    isSendWedged = sender.sendState.isWedged(),
                )
            }.toImmutableList()
        )
    }?.toImmutableList() ?: persistentListOf()
}

/**
 * An unrecoverable send failure blocks the room's send queue until the request is retried or aborted.
 * [QueueWedgeError.ExpiredAccessToken] is excluded: the SDK retries it once the access token is refreshed.
 */
private fun RustEventSendState?.isWedged(): Boolean {
    return this is RustEventSendState.SendingFailed &&
        !isRecoverable &&
        error !is QueueWedgeError.ExpiredAccessToken
}

private fun Map<String, RustReceipt>.map(): ImmutableList<Receipt> {
    return map {
        Receipt(
            userId = UserId(it.key),
            timestamp = it.value.timestamp?.toLong() ?: 0
        )
    }
        .sortedByDescending { it.timestamp }
        .toImmutableList()
}

private fun RustEventTimelineItemDebugInfo.map(): TimelineItemDebugInfo {
    return TimelineItemDebugInfo(
        model = model,
        originalJson = originalJson,
        latestEditedJson = latestEditJson,
    )
}

private fun RustEventItemOrigin.map(): TimelineItemEventOrigin {
    return when (this) {
        RustEventItemOrigin.LOCAL -> TimelineItemEventOrigin.LOCAL
        RustEventItemOrigin.SYNC -> TimelineItemEventOrigin.SYNC
        RustEventItemOrigin.PAGINATION -> TimelineItemEventOrigin.PAGINATION
        RustEventItemOrigin.CACHE -> TimelineItemEventOrigin.CACHE
    }
}

private fun ShieldState?.map(): MessageShield? {
    this ?: return null
    val shieldStateCode = when (this) {
        is ShieldState.Grey -> code
        is ShieldState.Red -> code
        ShieldState.None -> null
    } ?: return null
    val isCritical = when (this) {
        ShieldState.None,
        is ShieldState.Grey -> false
        is ShieldState.Red -> true
    }
    return when (shieldStateCode) {
        TimelineEventShieldStateCode.AUTHENTICITY_NOT_GUARANTEED -> MessageShield.AuthenticityNotGuaranteed(isCritical)
        TimelineEventShieldStateCode.UNKNOWN_DEVICE -> MessageShield.UnknownDevice(isCritical)
        TimelineEventShieldStateCode.UNSIGNED_DEVICE -> MessageShield.UnsignedDevice(isCritical)
        TimelineEventShieldStateCode.UNVERIFIED_IDENTITY -> MessageShield.UnverifiedIdentity(isCritical)
        TimelineEventShieldStateCode.SENT_IN_CLEAR -> MessageShield.SentInClear(isCritical)
        TimelineEventShieldStateCode.VERIFICATION_VIOLATION -> MessageShield.VerificationViolation(isCritical)
        TimelineEventShieldStateCode.MISMATCHED_SENDER -> MessageShield.MismatchedSender(isCritical)
    }
}

private fun EventOrTransactionId.eventId(): EventId? {
    return (this as? EventOrTransactionId.EventId)?.let { EventId(it.eventId) }
}

private fun EventOrTransactionId.transactionId(): TransactionId? {
    return (this as? EventOrTransactionId.TransactionId)?.let { TransactionId(it.transactionId) }
}
