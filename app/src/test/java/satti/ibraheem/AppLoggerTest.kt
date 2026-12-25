package satti.ibraheem

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import satti.ibraheem.model.LogLevel
import satti.ibraheem.util.AppLogger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AppLoggerTest {

    @Before
    fun setUp() {
        AppLogger.setMinLogLevel(LogLevel.VERBOSE, pruneBuffered = false)
        AppLogger.clear()
        // Clear any initial INFO message added by clear()
        AppLogger.setMinLogLevel(LogLevel.ERROR, pruneBuffered = true)
        AppLogger.setMinLogLevel(LogLevel.VERBOSE, pruneBuffered = true)
        AppLogger.setDebugMode(false)
    }

    @After
    fun tearDown() {
        AppLogger.setMinLogLevel(LogLevel.DEBUG, pruneBuffered = true)
        AppLogger.setDebugMode(false)
    }

    @Test
    fun log_whenDebugModeIsOff_retainsOnlyWarningsAndErrors_andRedactsSecrets() {
        AppLogger.setDebugMode(false)
        AppLogger.setMinLogLevel(LogLevel.VERBOSE, pruneBuffered = true)

        AppLogger.v("Tag", "verbose msg")
        AppLogger.d("Tag", "debug msg")
        AppLogger.i("Tag", "info msg")
        AppLogger.w("Tag", "warn token=abc123def")
        AppLogger.e("Tag", "error", "Authorization: Bearer supersecret99 pin=4829")
        AppLogger.clear() // INFO clear log is ignored when debug mode is off
        AppLogger.w("Tag", "post-clear warn")
        AppLogger.e("Tag", "post-clear error token=xyz987")

        val captured = AppLogger.logs.value
        assertEquals(listOf(LogLevel.WARN, LogLevel.ERROR), captured.map { it.level })
        assertEquals("post-clear warn", captured[0].message)
        assertEquals("post-clear error token=[REDACTED]", captured[1].message)
    }

    @Test
    fun redactSecrets_scrubsBearerTokensPinsAndPasswords() {
        val raw = "Authorization: Bearer tok_12345 pin: 4829 password=\"my pass\" sig=deadbeef"
        val redacted = AppLogger.redactSecrets(raw)
        assertTrue(!redacted.contains("tok_12345"))
        assertTrue(!redacted.contains("4829"))
        assertTrue(!redacted.contains("my pass"))
        assertTrue(!redacted.contains("deadbeef"))
        assertTrue(redacted.contains("Bearer [REDACTED]"))
    }

    @Test
    fun log_filtersOutEntriesBelowSelectedMinLevel() {
        AppLogger.setDebugMode(true)
        AppLogger.setMinLogLevel(LogLevel.WARN, pruneBuffered = true)

        AppLogger.v("Tag", "verbose msg")
        AppLogger.d("Tag", "debug msg")
        AppLogger.i("Tag", "info msg")
        AppLogger.w("Tag", "warn msg")
        AppLogger.e("Tag", "error msg")

        val captured = AppLogger.logs.value
        assertEquals(listOf(LogLevel.WARN, LogLevel.ERROR), captured.map { it.level })
    }

    @Test
    fun setMinLogLevel_withPruneBuffered_removesLowerPriorityLogsAndRespectsErrorOnly() {
        AppLogger.setDebugMode(true)
        AppLogger.setMinLogLevel(LogLevel.VERBOSE, pruneBuffered = true)
        AppLogger.v("Tag", "v")
        AppLogger.d("Tag", "d")
        AppLogger.i("Tag", "i")
        AppLogger.w("Tag", "w")
        AppLogger.e("Tag", "e")
        assertEquals(5, AppLogger.logs.value.size)

        AppLogger.setMinLogLevel(LogLevel.ERROR, pruneBuffered = true)
        // Debug mode toggle must not reset minLevel below ERROR
        AppLogger.setDebugMode(true)
        assertEquals(LogLevel.ERROR, AppLogger.minLevel.value)

        // New lower-priority logs must be ignored
        AppLogger.i("Tag", "ignored info")
        AppLogger.w("Tag", "ignored warn")
        AppLogger.clear() // clear()'s internal INFO log must also be filtered at ERROR level
        assertTrue(AppLogger.logs.value.isEmpty())

        AppLogger.e("Tag", "kept error")
        assertEquals(listOf("kept error"), AppLogger.logs.value.map { it.message })

        // Turning debug mode back off still retains ERROR breadcrumbs while blocking lower levels
        AppLogger.setDebugMode(false)
        AppLogger.i("Tag", "ignored info when debug mode off")
        AppLogger.e("Tag", "kept error when debug mode off")
        assertEquals(
            listOf("kept error", "kept error when debug mode off"),
            AppLogger.logs.value.map { it.message }
        )
    }

    @Test
    fun formattedTime_cachesCleanTimestampAcrossReads() {
        val entry = satti.ibraheem.model.AppLogEntry(
            id = 42L,
            timestamp = 1_700_000_000_123L,
            level = LogLevel.INFO,
            tag = "Cache",
            message = "Test entry"
        )
        val first = entry.formattedTime
        val second = entry.formattedTime
        assertEquals(first, second)
        assertTrue("Expected HH:mm:ss.SSS format, got $first", Regex("""\d{2}:\d{2}:\d{2}\.\d{3}""").matches(first))
    }
}
