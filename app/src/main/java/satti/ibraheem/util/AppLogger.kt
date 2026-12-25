package satti.ibraheem.util

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import satti.ibraheem.model.AppLogEntry
import satti.ibraheem.model.LogLevel

object AppLogger {

    private const val MAX_LOGS = 500

    private val _logs = MutableStateFlow<List<AppLogEntry>>(emptyList())
    val logs: StateFlow<List<AppLogEntry>> = _logs.asStateFlow()

    private val _minLevel = MutableStateFlow(LogLevel.DEBUG)
    val minLevel: StateFlow<LogLevel> = _minLevel.asStateFlow()

    private val _isDebugMode = MutableStateFlow(false)
    val isDebugMode: StateFlow<Boolean> = _isDebugMode.asStateFlow()

    fun setDebugMode(enabled: Boolean) {
        _isDebugMode.value = enabled
    }

    fun setMinLogLevel(level: LogLevel, pruneBuffered: Boolean = false) {
        _minLevel.value = level
        if (pruneBuffered) {
            _logs.update { current ->
                current.filter { it.level.priority >= level.priority }
            }
        }
    }

    private val SECRET_VALUE_REGEX = Regex(
        """(?i)\b(authorization|bearer|token|auth_token|master_token|pin|password|passwd|sig|signature|secret)\b(\s*[:=]\s*(?:bearer\s+)?|\s+)(?:"[^"]*"|'[^']*'|[^\s,&;]+)""",
    )

    internal fun redactSecrets(input: String): String =
        SECRET_VALUE_REGEX.replace(input) { match ->
            "${match.groupValues[1]}${match.groupValues[2]}[REDACTED]"
        }

    fun log(level: LogLevel, tag: String, message: String, details: String? = null) {
        if ((!_isDebugMode.value && level.priority < LogLevel.WARN.priority) || level.priority < _minLevel.value.priority) {
            return
        }

        val safeMessage = redactSecrets(message)
        val safeDetails = details?.let { redactSecrets(it) }
        val entry = AppLogEntry(
            level = level,
            tag = tag,
            message = safeMessage,
            details = safeDetails
        )

        // Native android LogCat mirror (only WARN/ERROR when debug mode is off)
        when (level) {
            LogLevel.VERBOSE -> if (_isDebugMode.value) android.util.Log.v(tag, "$safeMessage ${safeDetails ?: ""}")
            LogLevel.DEBUG -> if (_isDebugMode.value) android.util.Log.d(tag, "$safeMessage ${safeDetails ?: ""}")
            LogLevel.INFO -> if (_isDebugMode.value) android.util.Log.i(tag, "$safeMessage ${safeDetails ?: ""}")
            LogLevel.WARN -> android.util.Log.w(tag, "$safeMessage ${safeDetails ?: ""}")
            LogLevel.ERROR -> android.util.Log.e(tag, "$safeMessage ${safeDetails ?: ""}")
        }

        _logs.update { current ->
            val updated = current + entry
            if (updated.size > MAX_LOGS) {
                updated.takeLast(MAX_LOGS)
            } else {
                updated
            }
        }
    }

    fun v(tag: String, message: String, details: String? = null) = log(LogLevel.VERBOSE, tag, message, details)
    fun d(tag: String, message: String, details: String? = null) = log(LogLevel.DEBUG, tag, message, details)
    fun i(tag: String, message: String, details: String? = null) = log(LogLevel.INFO, tag, message, details)
    fun w(tag: String, message: String, details: String? = null) = log(LogLevel.WARN, tag, message, details)
    fun e(tag: String, message: String, details: String? = null) = log(LogLevel.ERROR, tag, message, details)

    fun clear() {
        _logs.value = emptyList()
        log(LogLevel.INFO, "AppLogger", "Logs cleared by user")
    }
}
