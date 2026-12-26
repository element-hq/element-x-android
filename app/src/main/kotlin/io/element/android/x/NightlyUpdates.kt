/*
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 */

package io.element.android.x

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import at.quickme.overdub.Updates
import at.quickme.overdub.app.OverdubApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.concurrent.thread
import kotlin.time.Duration.Companion.seconds

internal object NightlyUpdates {
    private const val SERVER = "https://overdub.quickme.at/element-x-android"
    private const val PUBLIC_KEY = "BMTiyS1K4vmrkiw/ws6efv6uusgI+7lrCbc+RFf7igL2hJhASurUP+tBHHm3HORuomEBDBCWwTSohgd/ykdkcYE="

    fun start(directory: String) {
        // UnifiedPush and background workers can start a process without an activity.
        Updates.start(directory, PUBLIC_KEY, OverdubApp, withUi = false)
        thread(name = "Overdub") { Updates.download(SERVER) }
    }

    fun observe(owner: LifecycleOwner) {
        if (BuildConfig.BUILD_TYPE != "nightly") return
        owner.lifecycleScope.launch {
            owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                Updates.opened()
                delay(5.seconds)
                Updates.worked()
                withContext(Dispatchers.IO) { Updates.download(SERVER) }
            }
        }
    }
}
