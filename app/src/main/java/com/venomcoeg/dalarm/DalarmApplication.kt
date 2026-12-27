package com.venomcoeg.dalarm

import android.app.Application
import com.venomcoeg.dalarm.data.ThemeManager
import com.venomcoeg.dalarm.util.AppSessionTracker
import com.venomcoeg.dalarm.util.FirebaseBootstrap

class DalarmApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        FirebaseBootstrap.initialize(this)
        AppSessionTracker.register(this)
        ThemeManager.applySavedTheme(this)
    }
}
