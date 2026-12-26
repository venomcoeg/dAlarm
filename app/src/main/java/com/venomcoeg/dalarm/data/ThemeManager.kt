package com.venomcoeg.dalarm.data

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate

object ThemeManager {
    enum class Theme(val title: String, val nightMode: Int) {
        DARK_SMOOTH("Dark Smooth", AppCompatDelegate.MODE_NIGHT_YES),
        LIGHT_SMOOTH("Light Smooth", AppCompatDelegate.MODE_NIGHT_NO)
    }

    private const val PREFERENCES_NAME = "dalarm_theme_preferences"
    private const val KEY_THEME = "selected_theme"

    fun selectedTheme(context: Context): Theme {
        val storedName = context.applicationContext
            .getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
            .getString(KEY_THEME, Theme.DARK_SMOOTH.name)
        return Theme.entries.firstOrNull { it.name == storedName } ?: Theme.DARK_SMOOTH
    }

    fun applySavedTheme(context: Context) {
        AppCompatDelegate.setDefaultNightMode(selectedTheme(context).nightMode)
    }

    fun setTheme(context: Context, theme: Theme) {
        context.applicationContext
            .getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_THEME, theme.name)
            .apply()
        AppCompatDelegate.setDefaultNightMode(theme.nightMode)
    }
}
