/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.cachecleaner.impl

import com.google.common.truth.Truth.assertThat
import io.element.android.libraries.androidutils.file.OutgoingFiles
import io.element.android.services.toolbox.test.systemclock.FakeSystemClock
import io.element.android.tests.testutils.testCoroutineDispatchers
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DefaultCacheCleanerTest {
    private companion object {
        const val A_TIMESTAMP = 1_000_000L
    }

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun `calling clearCache actually removes file in the SUBDIRS_TO_CLEANUP list`() = runTest {
        // Create temp subdirs and fill with 2 files each
        DefaultCacheCleaner.SUBDIRS_TO_CLEANUP.forEach {
            File(temporaryFolder.root, it).apply {
                mkdirs()
                File(this, "temp1").createNewFile()
                File(this, "temp2").createNewFile()
            }
        }

        // Clear cache
        aCacheCleaner().clearCache()

        // Check the files are gone but the sub dirs are not.
        DefaultCacheCleaner.SUBDIRS_TO_CLEANUP.forEach {
            File(temporaryFolder.root, it).apply {
                assertThat(exists()).isTrue()
                assertThat(isDirectory).isTrue()
                assertThat(listFiles()).isEmpty()
            }
        }
    }

    @Test
    fun `calling clearCache removes outgoing files abandoned by a previous process`() = runTest {
        val file = anOutgoingFileLastModifiedAt(A_TIMESTAMP)

        aCacheCleaner(startedAt = A_TIMESTAMP + 1).clearCache()

        assertThat(file.exists()).isFalse()
    }

    @Test
    fun `calling clearCache leaves outgoing files of this process alone`() = runTest {
        val file = anOutgoingFileLastModifiedAt(A_TIMESTAMP)

        aCacheCleaner(startedAt = A_TIMESTAMP).clearCache()

        // A screen restored along with the process is already writing here.
        assertThat(file.exists()).isTrue()
    }

    private fun anOutgoingFileLastModifiedAt(timestamp: Long): File {
        return OutgoingFiles(temporaryFolder.root).newDirectory().newFile().also {
            check(it.parentFile!!.setLastModified(timestamp))
        }
    }

    @Test
    fun `clear cache fails silently`() = runTest {
        // Set cache dir as unreadable, unwritable and unexecutable so that the deletion fails.
        check(temporaryFolder.root.setReadable(false))
        check(temporaryFolder.root.setWritable(false))
        check(temporaryFolder.root.setExecutable(false))

        aCacheCleaner().clearCache()
    }

    private fun TestScope.aCacheCleaner(startedAt: Long = A_TIMESTAMP) = DefaultCacheCleaner(
        coroutineScope = this,
        dispatchers = this.testCoroutineDispatchers(true),
        cacheDir = temporaryFolder.root,
        systemClock = FakeSystemClock(startedAt),
    )
}
