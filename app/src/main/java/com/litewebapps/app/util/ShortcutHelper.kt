package com.litewebapps.app.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.litewebapps.app.R
import com.litewebapps.app.data.AppPreferences
import com.litewebapps.app.data.WebAppItem
import com.litewebapps.app.ui.WebAppActivity

/**
 * Launches web apps in isolated tasks and pins Home Screen shortcuts.
 */
object ShortcutHelper {
    const val SCHEME = "liteweb"
    const val HOST_APP = "app"
    const val EXTRA_APP_ID = "extra_app_id"

    fun buildLaunchIntent(context: Context, app: WebAppItem, separateWindow: Boolean): Intent {
        return Intent(context, WebAppActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = Uri.parse("$SCHEME://$HOST_APP/${app.id}")
            putExtra(EXTRA_APP_ID, app.id)
            if (separateWindow) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT)
            }
        }
    }

    fun launchApp(context: Context, app: WebAppItem) {
        val separate = AppPreferences(context).separateWindows
        context.startActivity(buildLaunchIntent(context, app, separate))
    }

    fun pinShortcut(context: Context, app: WebAppItem) {
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(context)) {
            Toast.makeText(context, R.string.shortcut_not_supported, Toast.LENGTH_SHORT).show()
            return
        }
        val iconBmp = FaviconManager.getCachedIcon(context, app.id)
            ?: FaviconManager.createMonogramIcon(app.name, app.accentColor)
        val launchIntent = buildLaunchIntent(context, app, separateWindow = true)

        val shortcut = ShortcutInfoCompat.Builder(context, "web_${app.id}")
            .setShortLabel(app.name.take(24))
            .setLongLabel(app.name)
            .setIcon(IconCompat.createWithBitmap(iconBmp))
            .setIntent(launchIntent)
            .build()

        ShortcutManagerCompat.requestPinShortcut(context, shortcut, null)
    }
}
