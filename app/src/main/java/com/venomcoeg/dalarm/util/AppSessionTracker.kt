package com.venomcoeg.dalarm.util

import android.app.Activity
import android.app.Application
import android.os.Bundle

/**
 * Melacak kapan seluruh Activity aplikasi benar-benar masuk background.
 * Perpindahan internal antar-Activity (Back dari menu/detail/darurat) tidak dihitung
 * sebagai keluar aplikasi sehingga tidak memicu PIN lock lagi.
 */
object AppSessionTracker : Application.ActivityLifecycleCallbacks {
    private var startedActivities = 0
    private var backgroundGeneration = 0L

    val currentBackgroundGeneration: Long
        get() = backgroundGeneration

    fun register(application: Application) {
        application.registerActivityLifecycleCallbacks(this)
    }

    override fun onActivityStarted(activity: Activity) {
        startedActivities++
    }

    override fun onActivityStopped(activity: Activity) {
        startedActivities = (startedActivities - 1).coerceAtLeast(0)
        if (startedActivities == 0 && !activity.isChangingConfigurations) {
            backgroundGeneration++
        }
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
    override fun onActivityResumed(activity: Activity) {}
    override fun onActivityPaused(activity: Activity) {}
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
    override fun onActivityDestroyed(activity: Activity) {}
}
