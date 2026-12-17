/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.poll.api.pollcontent

import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import io.element.android.libraries.matrix.api.poll.PollAnswer

/**
 * The states are ordered following the lifecycle of a poll: open, then ended.
 * The text of each answer describes its state.
 */
class PollAnswerItemPreviewParam : PreviewParameterProvider<PollAnswerItem> {
    override val values: Sequence<PollAnswerItem>
        get() = sequenceOf(
            // Open
            aPollAnswerItem(
                answer = PollAnswer("option_1", "Disclosed, not selected"),
            ),
            aPollAnswerItem(
                answer = PollAnswer("option_2", "Disclosed, selected"),
                isSelected = true,
            ),
            aPollAnswerItem(
                answer = PollAnswer("option_3", "Undisclosed, not selected"),
                showVotes = false,
            ),
            aPollAnswerItem(
                answer = PollAnswer("option_4", "Undisclosed, selected"),
                showVotes = false,
                isSelected = true,
            ),
            aPollAnswerItem(
                answer = PollAnswer("option_5", "Disabled, not selected (maximum number of selections reached)"),
                isEnabled = false,
            ),
            aPollAnswerItem(
                answer = PollAnswer(
                    "option_6",
                    "Disclosed, not selected, with a very long answer text that should wrap on several lines without overlapping the votes count"
                ),
            ),
            // Ended
            aPollAnswerItem(
                answer = PollAnswer("option_7", "Ended, winner, not selected"),
                isEnabled = false,
                isWinner = true,
            ),
            aPollAnswerItem(
                answer = PollAnswer("option_8", "Ended, winner, selected"),
                isEnabled = false,
                isWinner = true,
                isSelected = true,
            ),
            aPollAnswerItem(
                answer = PollAnswer("option_9", "Ended, not winner, selected"),
                isEnabled = false,
                isSelected = true,
            ),
            aPollAnswerItem(
                answer = PollAnswer("option_10", "Ended, not winner, not selected"),
                isEnabled = false,
            ),
        )
}
