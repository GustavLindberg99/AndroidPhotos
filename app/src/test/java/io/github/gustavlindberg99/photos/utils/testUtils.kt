package io.github.gustavlindberg99.photos.utils

import android.os.Looper
import kotlinx.coroutines.withTimeout
import org.robolectric.Shadows
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Advances the virtual time and waits for any Dispatchers.IO threads to finish. We need to separate virtual time and real time in unit tests so that we can make sure that an upload operation takes the exact time for simulated "network latencies" while ignoring the real time it takes to run background threads.
 *
 * @param duration  The duration to wait in virtual time.
 */
public suspend fun advanceVirtualTimeAndAwaitIo(duration: Duration) {
    // Advance virtual time so that the delay in StorageClientMock finishes
    ShadowLooper.idleMainLooper(duration.inWholeMilliseconds, TimeUnit.MILLISECONDS)

    // Wait in real time (without advancing virtual time) for Dispatchers.IO threads to finish and post their continuations back to the Main Looper
    withTimeout(2.seconds) {
        while (true) {
            ShadowLooper.idleMainLooper()
            // Once active uploads drop or Main Looper stays empty after a tiny real pause, IO is done
            Thread.sleep(5)
            if (Shadows.shadowOf(Looper.getMainLooper()).isIdle) {
                ShadowLooper.idleMainLooper()
                if (Shadows.shadowOf(Looper.getMainLooper()).isIdle) {
                    break
                }
            }
        }
    }
}