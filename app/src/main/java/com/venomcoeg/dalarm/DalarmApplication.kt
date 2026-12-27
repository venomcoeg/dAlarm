package com.venomcoeg.dalarm

import android.app.Application
import com.venomcoeg.dalarm.data.ThemeManager
import com.venomcoeg.dalarm.util.AppSessionTracker

class DalarmApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AppSessionTracker.register(this)
        ThemeManager.applySavedTheme(this)
    }
}
