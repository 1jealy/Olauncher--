package app.olaunchercf.helper

import android.app.Activity
import android.content.pm.LauncherApps
import android.os.Build
import android.os.Bundle
import app.olaunchercf.R

/**
 * Accepts "Add to home screen" requests, e.g. installing a web app from Chrome or Samsung Internet.
 * The shortcut then shows up in the app drawer. There is no UI: the request is accepted right away.
 */
class PinShortcutActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                val launcherApps = getSystemService(LAUNCHER_APPS_SERVICE) as LauncherApps
                val request = launcherApps.getPinItemRequest(intent)
                if (request != null && request.isValid && request.requestType == LauncherApps.PinItemRequest.REQUEST_TYPE_SHORTCUT) {
                    if (request.accept()) {
                        val label = request.shortcutInfo?.shortLabel ?: ""
                        showToastShort(this, getString(R.string.shortcut_added, label))
                    }
                }
            } catch (_: Exception) { }
        }
        finish()
    }
}
