/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.api.timeline.item.event

import androidx.compose.runtime.Immutable
import io.element.android.libraries.matrix.api.core.UserId
import io.element.android.libraries.matrix.api.media.ImageInfo
import io.element.android.libraries.matrix.api.media.MediaSource
import io.element.android.libraries.matrix.api.notification.CallIntent
import io.element.android.libraries.matrix.api.poll.PollAnswer
import io.element.android.libraries.matrix.api.poll.PollKind
import io.element.android.libraries.matrix.api.room.location.AssetType
import io.element.android.libraries.matrix.api.room.location.LiveLocationInfo
import io.element.android.libraries.matrix.api.timeline.item.EventThreadInfo
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableMap

@Immutable
sealed interface EventContent

data class MessageContent(
    val body: String,
    val inReplyTo: InReplyTo?,
    val isEdited: Boolean,
    val threadInfo: EventThreadInfo?,
    val type: MessageType,
) : EventContent

data class RedactedContent(
    val threadInfo: EventThreadInfo?,
) : EventContent

data class StickerContent(
    val filename: String,
    val body: String?,
    val info: ImageInfo,
    val source: MediaSource,
    val threadInfo: EventThreadInfo?,
) : EventContent {
    val bestDescription: String
        get() = body ?: filename
}

data class PollContent(
    val question: String,
    val kind: PollKind,
    val maxSelections: ULong,
    val answers: ImmutableList<PollAnswer>,
    val votes: ImmutableMap<String, ImmutableList<UserId>>,
    val endTime: ULong?,
    val isEdited: Boolean,
    val threadInfo: EventThreadInfo?,
) : EventContent

data class UnableToDecryptContent(
    val data: Data,
    val threadInfo: EventThreadInfo?,
) : EventContent {
    @Immutable
    sealed interface Data {
        data class OlmV1Curve25519AesSha2(
            val senderKey: String
        ) : Data

        data class MegolmV1AesSha2(
            val sessionId: String,
            val utdCause: UtdCause
        ) : Data

        data object Unknown : Data
    }
}

data class RoomMembershipContent(
    val userId: UserId,
    val userDisplayName: String?,
    val change: MembershipChange?,
    val reason: String?,
) : EventContent

data class ProfileChangeContent(
    val displayName: String?,
    val prevDisplayName: String?,
    val avatarUrl: String?,
    val prevAvatarUrl: String?
) : EventContent

data class StateContent(
    val stateKey: String,
    val content: OtherState
) : EventContent

data class FailedToParseMessageLikeContent(
    val eventType: String,
    val error: String
) : EventContent

data class FailedToParseStateContent(
    val eventType: String,
    val stateKey: String,
    val error: String
) : EventContent

data class LiveLocationContent(
    val isLive: Boolean,
    val description: String?,
    val startTimestamp: Long,
    val timeout: Long,
    val assetType: AssetType?,
    val locations: List<LiveLocationInfo>,
) : EventContent {
    val endTimestamp = startTimestamp + timeout
}

data object LegacyCallInviteContent : EventContent

data class CallNotifyContent(
    val callIntent: CallIntent,
    val declinedBy: List<UserId>,
    val activeMembers: List<UserId>,
    val isJoined: Boolean,
    val callStartTsMillis: Long?,
) : EventContent

data object UnknownContent : EventContent

fun EventContent.isMediaContent(): Boolean {
    return when (this) {
        is MessageContent -> type is MessageTypeWithAttachment || type is GalleryMessageType
        is StickerContent -> true
        is RedactedContent,
        is PollContent,
        is UnableToDecryptContent,
        is RoomMembershipContent,
        is ProfileChangeContent,
        is StateContent,
        is FailedToParseMessageLikeContent,
        is FailedToParseStateContent,
        is LiveLocationContent,
        LegacyCallInviteContent,
        is CallNotifyContent,
        UnknownContent -> false
    }
}

fun EventContent.mediaSources(): List<MediaSource> {
    return when (this) {
        is MessageContent -> mediaSources()
        is StickerContent -> listOfNotNull(source, info.thumbnailSource)
        is RedactedContent,
        is PollContent,
        is UnableToDecryptContent,
        is RoomMembershipContent,
        is ProfileChangeContent,
        is StateContent,
        is FailedToParseMessageLikeContent,
        is FailedToParseStateContent,
        is LiveLocationContent,
        LegacyCallInviteContent,
        is CallNotifyContent,
        UnknownContent -> emptyList()
    }
}

fun MessageContent.mediaSources(): List<MediaSource> {
    return when (val messageType = type) {
        is MessageTypeWithAttachment -> when (messageType) {
            is ImageMessageType -> listOfNotNull(messageType.source, messageType.info?.thumbnailSource)
            is VideoMessageType -> listOfNotNull(messageType.source, messageType.info?.thumbnailSource)
            is AudioMessageType -> listOf(messageType.source)
            is VoiceMessageType -> listOf(messageType.source)
            is FileMessageType -> listOfNotNull(messageType.source, messageType.info?.thumbnailSource)
            is StickerMessageType -> emptyList()
        }
        is GalleryMessageType -> messageType.items.flatMap { it.mediaSources() }
        is EmoteMessageType,
        is LocationMessageType,
        is NoticeMessageType,
        is TextMessageType,
        is OtherMessageType -> emptyList()
    }
}
