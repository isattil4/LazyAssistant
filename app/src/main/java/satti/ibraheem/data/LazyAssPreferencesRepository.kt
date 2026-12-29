package satti.ibraheem.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.SharedPreferencesMigration
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import satti.ibraheem.model.AppThemeMode
import satti.ibraheem.model.DashboardControlElement
import androidx.core.content.edit
import satti.ibraheem.util.AppLogger
import satti.ibraheem.util.HapticIntensity
import satti.ibraheem.util.LocalSecretBox
import java.io.IOException

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(
    name = "lazyass_settings",
    produceMigrations = { context ->
        listOf(SharedPreferencesMigration(context, "lazyass_settings"))
    }
)

private val KEY_HAPTIC_ENABLED = booleanPreferencesKey("haptic_enabled")
private val KEY_HAPTIC_INTENSITY = stringPreferencesKey("haptic_intensity")
private val KEY_HAPTIC_BUTTONS = booleanPreferencesKey("haptic_buttons")
private val KEY_HAPTIC_SLIDERS = booleanPreferencesKey("haptic_sliders")
private val KEY_HAPTIC_POWER = booleanPreferencesKey("haptic_power")
private val KEY_HEARTBEAT_ENABLED = booleanPreferencesKey("heartbeat_enabled")
private val KEY_HEARTBEAT_INTERVAL = intPreferencesKey("heartbeat_interval")
private val KEY_VLC_SEEK_SECONDS = intPreferencesKey("vlc_seek_seconds")
private val KEY_DEMO_EXPLICIT = booleanPreferencesKey("demo_mode_user_explicitly_enabled")
private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
private val KEY_AMOLED_DARK = booleanPreferencesKey("amoled_dark")
private val KEY_DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
private val KEY_PORTRAIT_LOCKED = booleanPreferencesKey("portrait_locked")
private val KEY_QUICK_TILES_REQUIRE_UNLOCK = booleanPreferencesKey("quick_tiles_require_unlock")
private val KEY_QUICK_TILES_SHUTDOWN_DELAY = intPreferencesKey("quick_tiles_shutdown_delay")
private val KEY_QUICK_TILES_RESTART_DELAY = intPreferencesKey("quick_tiles_restart_delay")
private val KEY_CONTROL_ORDER = stringPreferencesKey("reorderable_control_order")
private val KEY_DEVICE_ID = stringPreferencesKey("device_id")
private val KEY_DEVICE_NAME = stringPreferencesKey("device_name")
private val KEY_DEVICE_ROLE = stringPreferencesKey("device_role")
private val KEY_DEVICE_TOKEN = stringPreferencesKey("device_token")
private val KEY_PROFILES_INITIALIZED = booleanPreferencesKey("profiles_initialized")
private val KEY_DEBUG_MODE = booleanPreferencesKey("debug_mode")
private val KEY_LOG_LEVEL = stringPreferencesKey("log_level")
private val KEY_VOLUME_KEYS_REMOTE = booleanPreferencesKey("volume_keys_control_remote")
private val KEY_LAST_APP_UPDATE_CHECK_MS = longPreferencesKey("last_app_update_check_ms")
private val KEY_DISMISSED_APP_UPDATE_CODE = intPreferencesKey("dismissed_app_update_code")
private val KEY_DISMISSED_COMPANION_UPDATE_VER = stringPreferencesKey("dismissed_companion_update_version")
private val KEY_CACHED_APP_UPD_VER = stringPreferencesKey("cached_app_update_version")
private val KEY_CACHED_APP_UPD_CODE = intPreferencesKey("cached_app_update_code")
private val KEY_CACHED_APP_UPD_CHANNEL = stringPreferencesKey("cached_app_update_channel")
private val KEY_CACHED_APP_UPD_NOTES = stringPreferencesKey("cached_app_update_notes")
private val KEY_CACHED_APP_UPD_URL = stringPreferencesKey("cached_app_update_url")
private val KEY_CACHED_APP_UPD_PUBLISHED = stringPreferencesKey("cached_app_update_published")

data class UserSettings(
    val hapticEnabled: Boolean = true,
    val hapticIntensity: HapticIntensity = HapticIntensity.MEDIUM,
    val hapticOnButtons: Boolean = true,
    val hapticOnSliders: Boolean = true,
    val hapticOnPowerActions: Boolean = true,
    val autoHeartbeatEnabled: Boolean = true,
    val heartbeatIntervalSeconds: Int = 5,
    val vlcSeekSeconds: Int = 10,
    val demoModeUserExplicitlyEnabled: Boolean = false,
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val isAmoledDark: Boolean = false,
    val isDynamicColor: Boolean = false,
    val isPortraitLocked: Boolean = false,
    val quickTilesRequireUnlock: Boolean = true,
    val quickTilesShutdownDelaySeconds: Int = 0,
    val quickTilesRestartDelaySeconds: Int = 0,
    val controlOrder: List<DashboardControlElement> = DashboardControlElement.DEFAULT_REORDERABLE_CONTROLS,
    val deviceId: String = "",
    val deviceName: String = "",
    val deviceRole: String = "admin",
    val deviceToken: String = "",
    val isDebugMode: Boolean = false,
    val logLevel: satti.ibraheem.model.LogLevel = satti.ibraheem.model.LogLevel.DEBUG,
    val volumeKeysControlRemote: Boolean = false,
    val lastAppUpdateCheckMs: Long = 0L,
    val dismissedAppUpdateCode: Int = 0,
    val dismissedCompanionUpdateVersion: String = "",
    val cachedAppUpdate: satti.ibraheem.network.AppUpdateInfo? = null
)

class LazyAssPreferencesRepository private constructor(private val context: Context) {

    private val dataStore = context.dataStore

    val settingsFlow: Flow<UserSettings> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { prefs ->
            val hapticIntensityStr = prefs[KEY_HAPTIC_INTENSITY] ?: HapticIntensity.MEDIUM.name
            val hapticIntensity = try {
                HapticIntensity.valueOf(hapticIntensityStr)
            } catch (e: IllegalArgumentException) {
                AppLogger.d(TAG, "Unknown haptic intensity '$hapticIntensityStr', falling back to MEDIUM: ${e.message}")
                HapticIntensity.MEDIUM
            }

            val themeModeStr = prefs[KEY_THEME_MODE] ?: AppThemeMode.SYSTEM.name
            val themeMode = try {
                AppThemeMode.valueOf(themeModeStr)
            } catch (e: IllegalArgumentException) {
                AppLogger.d(TAG, "Unknown theme mode '$themeModeStr', falling back to SYSTEM: ${e.message}")
                AppThemeMode.SYSTEM
            }

            val rawControlOrder = prefs[KEY_CONTROL_ORDER]
            val controlOrder = parseControlOrder(rawControlOrder)

            val logLevelStr = prefs[KEY_LOG_LEVEL] ?: satti.ibraheem.model.LogLevel.DEBUG.name
            val logLevel = satti.ibraheem.model.LogLevel.fromString(logLevelStr)

            val cachedCode = prefs[KEY_CACHED_APP_UPD_CODE] ?: 0
            val cachedVer = prefs[KEY_CACHED_APP_UPD_VER].orEmpty()
            val cachedUpdate = if (cachedCode > 0 && cachedVer.isNotBlank()) {
                satti.ibraheem.network.AppUpdateInfo(
                    versionName = cachedVer,
                    versionCode = cachedCode,
                    channel = prefs[KEY_CACHED_APP_UPD_CHANNEL].orEmpty().ifBlank { "stable" },
                    publishedAt = prefs[KEY_CACHED_APP_UPD_PUBLISHED].orEmpty(),
                    releaseNotes = prefs[KEY_CACHED_APP_UPD_NOTES].orEmpty(),
                    url = prefs[KEY_CACHED_APP_UPD_URL].orEmpty()
                )
            } else null

            UserSettings(
                hapticEnabled = prefs[KEY_HAPTIC_ENABLED] ?: true,
                hapticIntensity = hapticIntensity,
                hapticOnButtons = prefs[KEY_HAPTIC_BUTTONS] ?: true,
                hapticOnSliders = prefs[KEY_HAPTIC_SLIDERS] ?: true,
                hapticOnPowerActions = prefs[KEY_HAPTIC_POWER] ?: true,
                autoHeartbeatEnabled = prefs[KEY_HEARTBEAT_ENABLED] ?: true,
                heartbeatIntervalSeconds = prefs[KEY_HEARTBEAT_INTERVAL] ?: 5,
                vlcSeekSeconds = prefs[KEY_VLC_SEEK_SECONDS] ?: 10,
                demoModeUserExplicitlyEnabled = prefs[KEY_DEMO_EXPLICIT] ?: false,
                themeMode = themeMode,
                isAmoledDark = prefs[KEY_AMOLED_DARK] ?: false,
                isDynamicColor = prefs[KEY_DYNAMIC_COLOR] ?: false,
                isPortraitLocked = prefs[KEY_PORTRAIT_LOCKED] ?: false,
                quickTilesRequireUnlock = prefs[KEY_QUICK_TILES_REQUIRE_UNLOCK] ?: true,
                quickTilesShutdownDelaySeconds = prefs[KEY_QUICK_TILES_SHUTDOWN_DELAY] ?: 0,
                quickTilesRestartDelaySeconds = prefs[KEY_QUICK_TILES_RESTART_DELAY] ?: 0,
                controlOrder = controlOrder,
                deviceId = prefs[KEY_DEVICE_ID] ?: "",
                deviceName = prefs[KEY_DEVICE_NAME] ?: "",
                deviceRole = prefs[KEY_DEVICE_ROLE] ?: "admin",
                deviceToken = LocalSecretBox.decrypt(prefs[KEY_DEVICE_TOKEN] ?: ""),
                isDebugMode = prefs[KEY_DEBUG_MODE] ?: false,
                logLevel = logLevel,
                volumeKeysControlRemote = prefs[KEY_VOLUME_KEYS_REMOTE] ?: false,
                lastAppUpdateCheckMs = prefs[KEY_LAST_APP_UPDATE_CHECK_MS] ?: 0L,
                dismissedAppUpdateCode = prefs[KEY_DISMISSED_APP_UPDATE_CODE] ?: 0,
                dismissedCompanionUpdateVersion = prefs[KEY_DISMISSED_COMPANION_UPDATE_VER].orEmpty(),
                cachedAppUpdate = cachedUpdate
            )
        }

    private suspend fun editPrefs(transform: (MutablePreferences) -> Unit) {
        withContext(Dispatchers.IO) {
            dataStore.edit(transform)
        }
    }

    suspend fun getSettings(): UserSettings = settingsFlow.first()

    suspend fun setHapticEnabled(enabled: Boolean) {
        editPrefs { it[KEY_HAPTIC_ENABLED] = enabled }
    }

    suspend fun setHapticIntensity(intensity: HapticIntensity) {
        editPrefs { it[KEY_HAPTIC_INTENSITY] = intensity.name }
    }

    suspend fun setHapticOnButtons(enabled: Boolean) {
        editPrefs { it[KEY_HAPTIC_BUTTONS] = enabled }
    }

    suspend fun setHapticOnSliders(enabled: Boolean) {
        editPrefs { it[KEY_HAPTIC_SLIDERS] = enabled }
    }

    suspend fun setHapticOnPowerActions(enabled: Boolean) {
        editPrefs { it[KEY_HAPTIC_POWER] = enabled }
    }

    suspend fun setAutoHeartbeatEnabled(enabled: Boolean) {
        editPrefs { it[KEY_HEARTBEAT_ENABLED] = enabled }
    }

    suspend fun setHeartbeatIntervalSeconds(seconds: Int) {
        editPrefs { it[KEY_HEARTBEAT_INTERVAL] = seconds.coerceIn(1, 120) }
    }

    suspend fun setVlcSeekSeconds(seconds: Int) {
        editPrefs { it[KEY_VLC_SEEK_SECONDS] = seconds.coerceIn(1, 300) }
    }

    suspend fun setDemoModeExplicit(enabled: Boolean) {
        editPrefs { it[KEY_DEMO_EXPLICIT] = enabled }
    }

    suspend fun setThemeMode(mode: AppThemeMode) {
        writeThemeModeMirror(context, mode)
        editPrefs { it[KEY_THEME_MODE] = mode.name }
    }

    suspend fun setAmoledDark(enabled: Boolean) {
        editPrefs { it[KEY_AMOLED_DARK] = enabled }
    }

    suspend fun setDynamicColor(enabled: Boolean) {
        editPrefs { it[KEY_DYNAMIC_COLOR] = enabled }
    }

    suspend fun setPortraitLocked(locked: Boolean) {
        editPrefs { it[KEY_PORTRAIT_LOCKED] = locked }
    }

    suspend fun setQuickTilesRequireUnlock(require: Boolean) {
        editPrefs { it[KEY_QUICK_TILES_REQUIRE_UNLOCK] = require }
    }

    suspend fun setQuickTilesShutdownDelaySeconds(seconds: Int) {
        editPrefs { it[KEY_QUICK_TILES_SHUTDOWN_DELAY] = seconds.coerceIn(0, 300) }
    }

    suspend fun setQuickTilesRestartDelaySeconds(seconds: Int) {
        editPrefs { it[KEY_QUICK_TILES_RESTART_DELAY] = seconds.coerceIn(0, 300) }
    }

    suspend fun setControlOrder(list: List<DashboardControlElement>) {
        editPrefs { it[KEY_CONTROL_ORDER] = list.joinToString(",") { item -> item.id } }
    }

    private fun parseControlOrder(saved: String?): List<DashboardControlElement> {
        if (saved.isNullOrBlank()) return DashboardControlElement.DEFAULT_REORDERABLE_CONTROLS
        val ids = saved.split(",").filter { it.isNotBlank() }
        val resolved = ids.mapNotNull { DashboardControlElement.fromId(it) }
        val missing = DashboardControlElement.DEFAULT_REORDERABLE_CONTROLS.filterNot { resolved.contains(it) }
        return if (resolved.isNotEmpty()) resolved + missing else DashboardControlElement.DEFAULT_REORDERABLE_CONTROLS
    }

    suspend fun getDeviceId(): String {
        val current = dataStore.data.first()[KEY_DEVICE_ID]
        if (!current.isNullOrBlank()) return current
        val generated = java.util.UUID.randomUUID().toString()
        editPrefs { it[KEY_DEVICE_ID] = generated }
        return generated
    }

    suspend fun getDeviceName(): String {
        val current = dataStore.data.first()[KEY_DEVICE_NAME]
        if (!current.isNullOrBlank()) return current
        val defaultName = android.os.Build.MODEL.takeIf { !it.isNullOrBlank() } ?: "Android Remote"
        editPrefs { it[KEY_DEVICE_NAME] = defaultName }
        return defaultName
    }

    suspend fun setDeviceName(name: String) {
        val clean = name.trim().takeIf { it.isNotBlank() } ?: (android.os.Build.MODEL ?: "Android Remote")
        editPrefs { it[KEY_DEVICE_NAME] = clean }
    }

    suspend fun setDeviceRole(role: String) {
        editPrefs { it[KEY_DEVICE_ROLE] = role }
    }

    suspend fun setDeviceToken(token: String) {
        val stored = if (token.isBlank()) "" else LocalSecretBox.encrypt(token)
        editPrefs { it[KEY_DEVICE_TOKEN] = stored }
    }

    suspend fun hasInitializedProfiles(): Boolean {
        return dataStore.data.first()[KEY_PROFILES_INITIALIZED] ?: false
    }

    suspend fun markProfilesInitialized() {
        editPrefs { it[KEY_PROFILES_INITIALIZED] = true }
    }

    suspend fun setDebugMode(enabled: Boolean) {
        editPrefs { it[KEY_DEBUG_MODE] = enabled }
    }

    suspend fun setLogLevel(level: satti.ibraheem.model.LogLevel) {
        editPrefs { it[KEY_LOG_LEVEL] = level.name }
    }

    suspend fun setVolumeKeysControlRemote(enabled: Boolean) {
        editPrefs { it[KEY_VOLUME_KEYS_REMOTE] = enabled }
    }

    suspend fun saveAppUpdateCheckResult(
        checkedAtMs: Long,
        availableUpdate: satti.ibraheem.network.AppUpdateInfo?
    ) {
        editPrefs { prefs ->
            prefs[KEY_LAST_APP_UPDATE_CHECK_MS] = checkedAtMs
            if (availableUpdate != null) {
                prefs[KEY_CACHED_APP_UPD_VER] = availableUpdate.versionName
                prefs[KEY_CACHED_APP_UPD_CODE] = availableUpdate.versionCode
                prefs[KEY_CACHED_APP_UPD_CHANNEL] = availableUpdate.channel
                prefs[KEY_CACHED_APP_UPD_NOTES] = availableUpdate.releaseNotes
                prefs[KEY_CACHED_APP_UPD_URL] = availableUpdate.url
                prefs[KEY_CACHED_APP_UPD_PUBLISHED] = availableUpdate.publishedAt
            } else {
                prefs.remove(KEY_CACHED_APP_UPD_VER)
                prefs.remove(KEY_CACHED_APP_UPD_CODE)
                prefs.remove(KEY_CACHED_APP_UPD_CHANNEL)
                prefs.remove(KEY_CACHED_APP_UPD_NOTES)
                prefs.remove(KEY_CACHED_APP_UPD_URL)
                prefs.remove(KEY_CACHED_APP_UPD_PUBLISHED)
            }
        }
    }

    suspend fun setDismissedUpdates(appVersionCode: Int?, companionVersion: String?) {
        editPrefs { prefs ->
            if (appVersionCode != null && appVersionCode > 0) {
                prefs[KEY_DISMISSED_APP_UPDATE_CODE] = appVersionCode
            }
            if (!companionVersion.isNullOrBlank()) {
                prefs[KEY_DISMISSED_COMPANION_UPDATE_VER] = companionVersion
            }
        }
    }

    companion object {
        private const val TAG = "PreferencesRepo"
        private const val THEME_MIRROR_PREFS = "lazyass_theme_mirror"
        private const val THEME_MIRROR_KEY = "theme_mode"

        @Volatile
        private var INSTANCE: LazyAssPreferencesRepository? = null

        fun readThemeModeMirror(context: Context): AppThemeMode {
            val raw = context.getSharedPreferences(THEME_MIRROR_PREFS, Context.MODE_PRIVATE)
                .getString(THEME_MIRROR_KEY, null)
                ?: return AppThemeMode.SYSTEM
            return try {
                AppThemeMode.valueOf(raw)
            } catch (e: IllegalArgumentException) {
                AppLogger.d(TAG, "Unknown mirrored theme mode '$raw', falling back to SYSTEM: ${e.message}")
                AppThemeMode.SYSTEM
            }
        }

        private fun writeThemeModeMirror(context: Context, mode: AppThemeMode) {
            context.getSharedPreferences(THEME_MIRROR_PREFS, Context.MODE_PRIVATE).edit {
                putString(THEME_MIRROR_KEY, mode.name)
            }
        }

        fun getInstance(context: Context): LazyAssPreferencesRepository {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: LazyAssPreferencesRepository(context.applicationContext).also {
                    INSTANCE = it
                }
            }
        }
    }
}
