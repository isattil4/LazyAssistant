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
    fun log_capturesNothingWhenDebugModeIsOff() {
        AppLogger.setDebugMode(false)
        AppLogger.setMinLogLevel(LogLevel.VERBOSE, pruneBuffered = true)

        AppLogger.v("Tag", "verbose msg")
        AppLogger.d("Tag", "debug msg")
        AppLogger.i("Tag", "info msg")
        AppLogger.w("Tag", "warn msg")
        AppLogger.e("Tag", "error msg")
        AppLogger.clear()

        assertTrue(AppLogger.logs.value.isEmpty())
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

        // Turning debug mode back off immediately stops capturing new logs including errors
        AppLogger.setDebugMode(false)
        AppLogger.e("Tag", "ignored error when debug mode off")
        assertEquals(listOf("kept error"), AppLogger.logs.value.map { it.message })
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
