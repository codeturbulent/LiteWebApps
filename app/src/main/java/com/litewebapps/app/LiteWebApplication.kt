package com.litewebapps.app

import android.app.Application
import com.google.android.material.color.DynamicColors
import com.litewebapps.app.data.AppPreferences

/**
 * Application entry point configuring global Material 3 theme and dynamic colors.
 */
class LiteWebApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        val prefs = AppPreferences(this)
        prefs.applyThemeMode()
        if (prefs.dynamicColors) {
            DynamicColors.applyToActivitiesIfAvailable(this)
        }
    }
}
