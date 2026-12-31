/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.attachments.preview.imageeditor

import android.content.Context
import androidx.core.net.toUri
import com.google.common.truth.Truth.assertThat
import io.element.android.libraries.mediaviewer.api.anImageMediaInfo
import io.element.android.libraries.mediaviewer.api.local.LocalMedia
import io.element.android.tests.testutils.robolectric.RobolectricTest
import io.element.android.tests.testutils.testCoroutineDispatchers
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.robolectric.RuntimeEnvironment

/**
 * The source can be deleted out from under the editor: pre-processing consumes a temporary
 * original, so every read has to survive the file being gone rather than take the screen down.
 */
class DefaultAttachmentImageEditorMissingSourceTest : RobolectricTest() {
    private val missingMedia = LocalMedia(
        uri = "file:///does/not/exist.jpg".toUri(),
        info = anImageMediaInfo(),
    )

    private fun TestScope.anEditor() = DefaultAttachmentImageEditor(
        context = RuntimeEnvironment.getApplication() as Context,
        dispatchers = testCoroutineDispatchers(),
    )

    @Test
    fun `normalizedSize returns null when the source is gone`() = runTest {
        assertThat(anEditor().normalizedSize(missingMedia)).isNull()
    }

    @Test
    fun `canEdit returns false when the source is gone and the name says nothing`() = runTest {
        val unknownType = missingMedia.copy(
            info = missingMedia.info.copy(mimeType = "application/octet-stream", fileExtension = "bin"),
        )

        assertThat(anEditor().canEdit(unknownType)).isFalse()
    }

    @Test
    fun `renderOriginal returns null when the source is gone`() = runTest {
        assertThat(anEditor().renderOriginal(missingMedia)).isNull()
    }
}
