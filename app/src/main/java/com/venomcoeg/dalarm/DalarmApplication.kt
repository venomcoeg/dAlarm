package com.venomcoeg.dalarm

import android.app.Application
import com.venomcoeg.dalarm.data.ThemeManager

class DalarmApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        ThemeManager.applySavedTheme(this)
    }
}
