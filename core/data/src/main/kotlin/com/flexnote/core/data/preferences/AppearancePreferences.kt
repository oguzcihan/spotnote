package com.flexnote.core.data.preferences

import android.content.Context

/** Light or dark app chrome. PDF pages stay paper-white in every mode. */
enum class ThemeMode(val label: String) {
    SYSTEM("System default"),
    LIGHT("Light"),
    DARK("Dark"),
}

/**
 * Appearance settings, read synchronously so that the first frame and the window background already
 * use the chosen theme instead of flashing the light one.
 */
class AppearancePreferences(context: Context) {

    private val prefs = context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

    var themeMode: ThemeMode
        get() = ThemeMode.entries.firstOrNull { it.name == prefs.getString(KEY_THEME_MODE, null) } ?: ThemeMode.SYSTEM
        set(value) {
            prefs.edit().putString(KEY_THEME_MODE, value.name).apply()
        }

    private companion object {
        const val FILE_NAME = "appearance"
        const val KEY_THEME_MODE = "theme_mode"
    }
}
