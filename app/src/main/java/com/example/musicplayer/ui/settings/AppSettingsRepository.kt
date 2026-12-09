package com.example.musicplayer.ui.settings

// Context: Persists app settings and playback preferences.

import android.content.Context
import androidx.media3.common.Player
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class AppThemeMode(val label: String) {
    SYSTEM("System default"),
    DARK("Dark"),
    LIGHT("Light"),
}

enum class DefaultRepeatMode(val label: String, val media3Mode: Int) {
    OFF("Off", Player.REPEAT_MODE_OFF),
    ALL("Repeat all", Player.REPEAT_MODE_ALL),
    ONE("Repeat one", Player.REPEAT_MODE_ONE),
}

/** App-private, lightweight persistence for preferences backed by real app behavior. */
class AppSettingsRepository(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(
        PREFERENCES_NAME,
        Context.MODE_PRIVATE,
    )

    private val _themeMode = MutableStateFlow(readEnum(KEY_THEME_MODE, AppThemeMode.SYSTEM))
    val themeMode = _themeMode.asStateFlow()

    private val _defaultShuffle = MutableStateFlow(preferences.getBoolean(KEY_DEFAULT_SHUFFLE, false))
    val defaultShuffle = _defaultShuffle.asStateFlow()

    private val _defaultRepeatMode = MutableStateFlow(readEnum(KEY_DEFAULT_REPEAT, DefaultRepeatMode.OFF))
    val defaultRepeatMode = _defaultRepeatMode.asStateFlow()

    private val _scanOnStartup = MutableStateFlow(preferences.getBoolean(KEY_SCAN_ON_STARTUP, true))
    val scanOnStartup = _scanOnStartup.asStateFlow()

    fun setThemeMode(value: AppThemeMode) {
        preferences.edit().putString(KEY_THEME_MODE, value.name).apply()
        _themeMode.value = value
    }

    fun setDefaultShuffle(enabled: Boolean) {
        preferences.edit().putBoolean(KEY_DEFAULT_SHUFFLE, enabled).apply()
        _defaultShuffle.value = enabled
    }

    fun setDefaultRepeatMode(value: DefaultRepeatMode) {
        preferences.edit().putString(KEY_DEFAULT_REPEAT, value.name).apply()
        _defaultRepeatMode.value = value
    }

    fun setScanOnStartup(enabled: Boolean) {
        preferences.edit().putBoolean(KEY_SCAN_ON_STARTUP, enabled).apply()
        _scanOnStartup.value = enabled
    }

    private inline fun <reified T : Enum<T>> readEnum(key: String, default: T): T {
        val stored = preferences.getString(key, null)
        return stored?.let { value -> enumValues<T>().firstOrNull { it.name == value } } ?: default
    }

    private companion object {
        const val PREFERENCES_NAME = "drop_app_settings"
        const val KEY_THEME_MODE = "theme_mode"
        const val KEY_DEFAULT_SHUFFLE = "default_shuffle"
        const val KEY_DEFAULT_REPEAT = "default_repeat"
        const val KEY_SCAN_ON_STARTUP = "scan_on_startup"
    }
}
