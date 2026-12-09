/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2024, 2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.textcomposer.impl.model

import android.net.Uri
import androidx.core.text.buildSpannedString
import androidx.core.text.inSpans
import com.google.common.truth.Truth.assertThat
import io.element.android.libraries.matrix.api.core.RoomAlias
import io.element.android.libraries.matrix.api.core.UserId
import io.element.android.libraries.matrix.api.core.toRoomIdOrAlias
import io.element.android.libraries.matrix.api.permalink.PermalinkData
import io.element.android.libraries.matrix.api.room.IntentionalMention
import io.element.android.libraries.matrix.test.A_ROOM_ALIAS
import io.element.android.libraries.matrix.test.A_ROOM_ID
import io.element.android.libraries.matrix.test.permalink.FakeMentionLinkBuilder
import io.element.android.libraries.matrix.test.permalink.FakePermalinkParser
import io.element.android.libraries.matrix.test.room.aRoomMember
import io.element.android.libraries.slashcommands.api.SlashCommandSuggestion
import io.element.android.libraries.textcomposer.impl.mentions.aMentionSpanProvider
import io.element.android.libraries.textcomposer.mentions.MentionSpan
import io.element.android.libraries.textcomposer.mentions.MentionType
import io.element.android.libraries.textcomposer.mentions.ResolvedSuggestion
import io.element.android.libraries.textcomposer.model.Suggestion
import io.element.android.libraries.textcomposer.model.SuggestionType
import io.element.android.libraries.textcomposer.model.aMarkdownTextEditorState
import io.element.android.tests.testutils.robolectric.RobolectricTest
import org.junit.Test

class MarkdownTextEditorStateTest : RobolectricTest() {
    @Test
    fun `insertText - inserts at the cursor position and moves the cursor after the inserted text`() {
        val state = aMarkdownTextEditorState(initialText = "Hello world", initialFocus = true).apply {
            selection = 5..5
        }
        state.insertText("😀")
        assertThat(state.text.value().toString()).isEqualTo("Hello😀 world")
        assertThat(state.selection).isEqualTo(7..7)
    }

    @Test
    fun `insertText - replaces the selected text`() {
        val state = aMarkdownTextEditorState(initialText = "Hello world", initialFocus = true).apply {
            selection = 6..11
        }
        state.insertText("😀")
        assertThat(state.text.value().toString()).isEqualTo("Hello 😀")
        assertThat(state.selection).isEqualTo(8..8)
    }

    @Test
    fun `insertText - replaces the text selected backwards`() {
        val state = aMarkdownTextEditorState(initialText = "Hello world", initialFocus = true).apply {
            selection = IntRange(start = 11, endInclusive = 6)
        }
        state.insertText("😀")
        assertThat(state.text.value().toString()).isEqualTo("Hello 😀")
        assertThat(state.selection).isEqualTo(8..8)
    }

    @Test
    fun `deleteBackward - removes the character before the cursor`() {
        val state = aMarkdownTextEditorState(initialText = "Hello", initialFocus = true).apply {
            selection = 5..5
        }
        state.deleteBackward()
        assertThat(state.text.value().toString()).isEqualTo("Hell")
        assertThat(state.selection).isEqualTo(4..4)
    }

    @Test
    fun `deleteBackward - removes an emoji made of several code points in one step`() {
        // Family joined by zero-width joiners (8 code units), thumbs-up with skin tone (4) and a flag (4)
        val state = aMarkdownTextEditorState(
            initialText = "Hi \uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67\uD83D\uDC4D\uD83C\uDFFD\uD83C\uDDE9\uD83C\uDDEA",
            initialFocus = true
        ).apply {
            selection = 19..19
        }
        state.deleteBackward()
        assertThat(state.text.value().toString()).isEqualTo("Hi \uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67\uD83D\uDC4D\uD83C\uDFFD")
        assertThat(state.selection).isEqualTo(15..15)
        state.deleteBackward()
        assertThat(state.text.value().toString()).isEqualTo("Hi \uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67")
        assertThat(state.selection).isEqualTo(11..11)
        state.deleteBackward()
        assertThat(state.text.value().toString()).isEqualTo("Hi ")
        assertThat(state.selection).isEqualTo(3..3)
    }

    @Test
    fun `deleteBackward - removes the selected text`() {
        val state = aMarkdownTextEditorState(initialText = "Hello world", initialFocus = true).apply {
            selection = IntRange(start = 11, endInclusive = 6)
        }
        state.deleteBackward()
        assertThat(state.text.value().toString()).isEqualTo("Hello ")
        assertThat(state.selection).isEqualTo(6..6)
    }

    @Test
    fun `deleteBackward - does nothing at the start of the text`() {
        val state = aMarkdownTextEditorState(initialText = "Hello", initialFocus = true).apply {
            selection = 0..0
        }
        state.deleteBackward()
        assertThat(state.text.value().toString()).isEqualTo("Hello")
        assertThat(state.selection).isEqualTo(0..0)
    }

    @Test
    fun `deleteBackward - removes a mention ending at the cursor as a whole`() {
        val state = aMarkdownTextEditorState(initialText = "Hello @", initialFocus = true).apply {
            currentSuggestion = Suggestion(start = 6, end = 7, type = SuggestionType.Mention, text = "")
        }
        val member = aRoomMember()
        val permalinkParser = FakePermalinkParser(result = { PermalinkData.UserLink(member.userId) })
        state.insertSuggestion(ResolvedSuggestion.Member(member), aMentionSpanProvider(permalinkParser = permalinkParser))
        assertThat(state.getMentions()).hasSize(1)
        // When a mention is followed by a space, the first deletion clears only the space and the second removes the entire mention.
        state.deleteBackward()
        state.deleteBackward()
        assertThat(state.text.value().toString()).isEqualTo("Hello ")
        assertThat(state.getMentions()).isEmpty()
        assertThat(state.selection).isEqualTo(6..6)
    }

    @Test
    fun `insertText - keeps the existing mentions`() {
        val state = aMarkdownTextEditorState(initialText = "Hello @", initialFocus = true).apply {
            currentSuggestion = Suggestion(start = 6, end = 7, type = SuggestionType.Mention, text = "")
        }
        val member = aRoomMember()
        val permalinkParser = FakePermalinkParser(result = { PermalinkData.UserLink(member.userId) })
        state.insertSuggestion(ResolvedSuggestion.Member(member), aMentionSpanProvider(permalinkParser = permalinkParser))
        state.insertText("😀")
        assertThat(state.text.value().toString()).isEqualTo("Hello @ 😀")
        assertThat(state.getMentions()).hasSize(1)
    }

    @Test
    fun `insertMention - room alias - getMentions return empty list`() {
        val state = aMarkdownTextEditorState(initialText = "Hello @", initialFocus = true)
        val suggestion = aRoomAliasSuggestion()
        val mentionSpanProvider = aMentionSpanProvider()
        state.insertSuggestion(suggestion, mentionSpanProvider)
        assertThat(state.getMentions()).isEmpty()
        assertThat(state.text.value().toString()).isEqualTo("Hello @")
    }

    @Test
    fun `insertSuggestion - room alias - with member but failed PermalinkBuilder result`() {
        val state = aMarkdownTextEditorState(initialText = "Hello #", initialFocus = true).apply {
            currentSuggestion = Suggestion(start = 6, end = 7, type = SuggestionType.Room, text = "")
        }
        val suggestion = aRoomAliasSuggestion()
        val permalinkParser = FakePermalinkParser(result = { PermalinkData.RoomLink(A_ROOM_ALIAS.toRoomIdOrAlias()) })
        val mentionSpanProvider = aMentionSpanProvider(permalinkParser = permalinkParser)
        state.insertSuggestion(suggestion, mentionSpanProvider)
        assertThat(state.text.value().toString()).isEqualTo("Hello # ")
    }

    @Test
    fun `insertSuggestion - room alias`() {
        val state = aMarkdownTextEditorState(initialText = "Hello #", initialFocus = true).apply {
            currentSuggestion = Suggestion(start = 6, end = 7, type = SuggestionType.Room, text = "")
        }
        val suggestion = aRoomAliasSuggestion()
        val permalinkParser = FakePermalinkParser(result = { PermalinkData.RoomLink(A_ROOM_ALIAS.toRoomIdOrAlias()) })
        val mentionSpanProvider = aMentionSpanProvider(permalinkParser = permalinkParser)
        state.insertSuggestion(suggestion, mentionSpanProvider)
        assertThat(state.text.value().toString()).isEqualTo("Hello # ")
    }

    @Test
    fun `insertSuggestion - command`() {
        val state = aMarkdownTextEditorState(initialText = "/rai", initialFocus = true).apply {
            currentSuggestion = Suggestion(start = 0, end = 3, type = SuggestionType.Command, text = "/rainbow")
        }
        val suggestion = aSlashCommandSuggestion()
        val permalinkParser = FakePermalinkParser(result = { PermalinkData.RoomLink(A_ROOM_ALIAS.toRoomIdOrAlias()) })
        val mentionSpanProvider = aMentionSpanProvider(permalinkParser = permalinkParser)
        state.insertSuggestion(suggestion, mentionSpanProvider)
        assertThat(state.text.value().toString()).isEqualTo("/rainbow ")
    }

    @Test
    fun `insertSuggestion - with no currentMentionSuggestion does nothing`() {
        val state = aMarkdownTextEditorState(initialText = "Hello @", initialFocus = true)
        val member = aRoomMember()
        val mention = ResolvedSuggestion.Member(member)
        val mentionSpanProvider = aMentionSpanProvider()
        state.insertSuggestion(mention, mentionSpanProvider)
        assertThat(state.getMentions()).isEmpty()
        assertThat(state.text.value().toString()).isEqualTo("Hello @")
    }

    @Test
    fun `insertSuggestion - with member`() {
        val state = aMarkdownTextEditorState(initialText = "Hello @", initialFocus = true).apply {
            currentSuggestion = Suggestion(start = 6, end = 7, type = SuggestionType.Mention, text = "")
        }
        val member = aRoomMember()
        val mention = ResolvedSuggestion.Member(member)
        val permalinkParser = FakePermalinkParser(result = { PermalinkData.UserLink(member.userId) })
        val mentionSpanProvider = aMentionSpanProvider(permalinkParser = permalinkParser)

        state.insertSuggestion(mention, mentionSpanProvider)

        val mentions = state.getMentions()
        assertThat(mentions).isNotEmpty()
        assertThat((mentions.firstOrNull() as? IntentionalMention.User)?.userId).isEqualTo(member.userId)
        assertThat(state.text.value().toString()).isEqualTo("Hello @ ")
    }

    @Test
    fun `insertSuggestion - with @room`() {
        val state = aMarkdownTextEditorState(initialText = "Hello @", initialFocus = true).apply {
            currentSuggestion = Suggestion(start = 6, end = 7, type = SuggestionType.Mention, text = "")
        }
        val mention = ResolvedSuggestion.AtRoom
        val permalinkParser = FakePermalinkParser(result = { PermalinkData.FallbackLink(Uri.EMPTY, false) })
        val mentionSpanProvider = aMentionSpanProvider(permalinkParser = permalinkParser)

        state.insertSuggestion(mention, mentionSpanProvider)

        val mentions = state.getMentions()
        assertThat(mentions).isNotEmpty()
        assertThat(mentions.firstOrNull()).isInstanceOf(IntentionalMention.Room::class.java)
        assertThat(state.text.value().toString()).isEqualTo("Hello @ ")
    }

    @Test
    fun `getMessageMarkdown - when there are no MentionSpans returns the same text`() {
        val text = "No mentions here"
        val state = aMarkdownTextEditorState(initialText = text, initialFocus = true)
        val markdown = state.getMessageMarkdown(FakeMentionLinkBuilder())
        assertThat(markdown).isEqualTo(text)
    }

    @Test
    fun `getMessageMarkdown - when there are MentionSpans returns the same text with links to the mentions`() {
        val text = "No mentions here"
        val mentionLinkBuilder = FakeMentionLinkBuilder(
            forUserLambda = { Result.success("https://matrix.to/#/$it") },
            forRoomAliasLambda = { Result.success("https://matrix.to/#/$it") },
        )
        val state = aMarkdownTextEditorState(initialText = text, initialFocus = true)
        state.text.update(aMarkdownTextWithMentions(), needsDisplaying = false)
        val markdown = state.getMessageMarkdown(mentionLinkBuilder = mentionLinkBuilder)
        assertThat(markdown).isEqualTo(
            "Hello [@alice:matrix.org](https://matrix.to/#/@alice:matrix.org) and everyone in @room" +
                " and a room [#room:domain.org](https://matrix.to/#/#room:domain.org)"
        )
        assertThat(state.text.value().toString()).isEqualTo("Hello @ and everyone in @ and a room #room:domain.org")
    }

    @Test
    fun `getMessageMarkdown - when there are MentionSpans and links use the matrix scheme, the mentions link to matrix URIs`() {
        val text = "No mentions here"
        val mentionLinkBuilder = FakeMentionLinkBuilder(
            forUserLambda = { Result.success("matrix:u/${it.value.removePrefix("@")}") },
            forRoomAliasLambda = { Result.success("matrix:r/${it.value.removePrefix("#")}") },
        )
        val state = aMarkdownTextEditorState(initialText = text, initialFocus = true)
        state.text.update(aMarkdownTextWithMentions(), needsDisplaying = false)
        val markdown = state.getMessageMarkdown(mentionLinkBuilder = mentionLinkBuilder)
        assertThat(markdown).isEqualTo(
            "Hello [@alice:matrix.org](matrix:u/alice:matrix.org) and everyone in @room" +
                " and a room [#room:domain.org](matrix:r/room:domain.org)"
        )
    }

    @Test
    fun `getMentions - when there are no MentionSpans returns empty list of mentions`() {
        val state = aMarkdownTextEditorState(initialText = "Hello @", initialFocus = true)
        assertThat(state.getMentions()).isEmpty()
    }

    @Test
    fun `getMentions - when there are MentionSpans returns a list of mentions`() {
        val state = aMarkdownTextEditorState(initialText = "Hello @", initialFocus = true)
        state.text.update(aMarkdownTextWithMentions(), needsDisplaying = false)
        val mentions = state.getMentions()
        assertThat(mentions).isNotEmpty()
        assertThat((mentions.firstOrNull() as? IntentionalMention.User)?.userId?.value).isEqualTo("@alice:matrix.org")
        assertThat(mentions.lastOrNull()).isInstanceOf(IntentionalMention.Room::class.java)
    }

    private fun aMarkdownTextWithMentions(): CharSequence {
        val userMentionSpan = MentionSpan(MentionType.User(UserId("@alice:matrix.org")))
        val atRoomMentionSpan = MentionSpan(MentionType.Everyone)
        val roomMentionSpan = MentionSpan(MentionType.Room(RoomAlias("#room:domain.org").toRoomIdOrAlias()))
        return buildSpannedString {
            append("Hello ")
            inSpans(userMentionSpan) {
                append("@")
            }
            append(" and everyone in ")
            inSpans(atRoomMentionSpan) {
                append("@")
            }
            append(" and a room ")
            inSpans(roomMentionSpan) {
                append("#room:domain.org")
            }
        }
    }

    private fun aRoomAliasSuggestion(): ResolvedSuggestion.Alias {
        return ResolvedSuggestion.Alias(
            roomAlias = A_ROOM_ALIAS,
            roomId = A_ROOM_ID,
            roomName = null,
            roomAvatarUrl = null
        )
    }

    private fun aSlashCommandSuggestion(): ResolvedSuggestion.Command {
        return ResolvedSuggestion.Command(
            command = SlashCommandSuggestion(
                command = "/rainbow",
                parameters = "param",
                description = "Make the text colorful 🌈",
            ),
        )
    }
}
