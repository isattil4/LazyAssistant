package satti.ibraheem

import android.os.Looper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertTrue
import org.robolectric.Shadows
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Runs a suspending DataStore/preferences operation off the Robolectric main thread
 * while continuing to drain the main looper so pending coroutines cannot AB-BA deadlock.
 */
internal fun runPrefsBlocking(timeoutMs: Long = 5_000L, block: suspend () -> Unit) {
    val error = AtomicReference<Throwable?>(null)
    val finished = AtomicBoolean(false)
    val job = CoroutineScope(Dispatchers.IO).launch {
        try {
            withTimeout(timeoutMs) { block() }
        } catch (t: Throwable) {
            error.set(t)
        } finally {
            finished.set(true)
        }
    }
    val deadlineNs = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs + 1_000L)
    while (!finished.get() && System.nanoTime() < deadlineNs) {
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(5)
    }
    job.cancel()
    error.get()?.let { throw it }
    assertTrue("Timed out waiting ${timeoutMs}ms for DataStore update", finished.get())
}

/**
 * Pumps the Robolectric main looper until [condition] holds or [maxWaitMs] of monotonic
 * wall-clock time elapses (avoiding premature timeouts when idleFor advances the fake clock).
 */
internal fun awaitMainCondition(maxWaitMs: Long = 5_000L, condition: () -> Boolean) {
    val deadlineNs = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(maxWaitMs)
    while (!condition() && System.nanoTime() < deadlineNs) {
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(25, TimeUnit.MILLISECONDS)
        Thread.sleep(10)
    }
    Shadows.shadowOf(Looper.getMainLooper()).idle()
    assertTrue("Timed out waiting ${maxWaitMs}ms for condition", condition())
}
