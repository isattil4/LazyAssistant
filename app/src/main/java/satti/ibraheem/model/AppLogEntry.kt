package satti.ibraheem.model

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class LogLevel(val priority: Int, val label: String) {
    VERBOSE(1, "VERBOSE"),
    DEBUG(2, "DEBUG"),
    INFO(3, "INFO"),
    WARN(4, "WARN"),
    ERROR(5, "ERROR");

    companion object {
        fun fromString(str: String?): LogLevel {
            return entries.find { it.name.equals(str, ignoreCase = true) } ?: INFO
        }
    }
}

data class AppLogEntry(
    val id: Long = System.nanoTime(),
    val timestamp: Long = System.currentTimeMillis(),
    val level: LogLevel,
    val tag: String,
    val message: String,
    val details: String? = null
) {
    val formattedTime: String = formatTimestamp(timestamp)

    companion object {
        private val timeFormatter = object : ThreadLocal<SimpleDateFormat>() {
            override fun initialValue(): SimpleDateFormat =
                SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault())
        }

        private fun formatTimestamp(timestamp: Long): String {
            return (timeFormatter.get() ?: SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault()))
                .format(Date(timestamp))
        }
    }
}
