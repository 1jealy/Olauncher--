package app.olaunchercf.helper

import android.accessibilityservice.AccessibilityService
import android.app.ActivityManager
import android.app.KeyguardManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.os.UserManager
import android.provider.Settings
import android.telecom.TelecomManager
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.olaunchercf.R
import app.olaunchercf.data.Constants
import app.olaunchercf.data.Prefs
import java.lang.ref.WeakReference
import java.util.concurrent.Executors

/**
 * Accessibility service used for
 *  - locking the screen / showing recents (gestures)
 *  - a launch countdown for apps that are not allowed and for delayed apps
 *  - sending a notification after a set time of continuous phone use
 *  - stopping the background processes of apps that are not allowed
 */
class ActionService : AccessibilityService() {

    private lateinit var prefs: Prefs
    private val handler = Handler(Looper.getMainLooper())
    private var usageStart = 0L
    private var receiverRegistered = false
    private val sleepExecutor = Executors.newSingleThreadExecutor()

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    stopUsageTimer()
                    if (overlayView != null) cancelOverlay()
                    launchableCache.clear()
                    sleepNotAllowedApps()
                }
                Intent.ACTION_USER_PRESENT -> startUsageTimer()
                Intent.ACTION_SCREEN_ON -> if (!isKeyguardLocked()) startUsageTimer()
            }
        }
    }

    private val usageRunnable = object : Runnable {
        override fun run() {
            val minutes = prefs.usageAlertMinutes
            if (minutes <= 0) return
            val usedMinutes = ((SystemClock.elapsedRealtime() - usageStart) / 60_000L).toInt()
            sendUsageNotification(usedMinutes)
            handler.postDelayed(this, minutes * 60_000L)
        }
    }

    override fun onServiceConnected() {
        instance = WeakReference(this)
        prefs = Prefs(this)

        if (!receiverRegistered) {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_USER_PRESENT)
            }
            registerReceiver(screenReceiver, filter)
            receiverRegistered = true
        }
        restartUsageTimer()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        instance = WeakReference(null)
        stopUsageTimer()
        removeOverlay()
        if (receiverRegistered) {
            try { unregisterReceiver(screenReceiver) } catch (_: Exception) { }
            receiverRegistered = false
        }
        return super.onUnbind(intent)
    }

    @RequiresApi(Build.VERSION_CODES.P)
    fun lockScreen(): Boolean {
        return performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
    }

    @RequiresApi(Build.VERSION_CODES.P)
    fun showRecents(): Boolean {
        return performGlobalAction(GLOBAL_ACTION_RECENTS)
    }

    // ---------- launch countdown for apps opened outside the launcher ----------
    //
    // In allowlist mode, apps that are not allowed get a countdown that covers the app itself.
    // (The selected delayed apps only wait when opened from the launcher.) The app is not relaunched, so an app in Secure Folder or a work
    // profile stays the one the user opened.

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        if (!::prefs.isInitialized) return

        val pkg = event.packageName?.toString() ?: return
        val className = event.className?.toString() ?: ""
        if (className.startsWith("android.widget.Toast")) return

        val now = SystemClock.elapsedRealtime()

        // a browser page opened inside another app (custom tab) belongs to that app
        if (isCustomTab(className)) return

        if (overlayPackage != null) {
            // events of the covered app, of the overlay itself, of the keyboard or the status bar
            if (pkg == overlayPackage || isNeutral(pkg)) return
            if (pkg == packageName && (className == CountdownOverlay::class.java.name || now - overlayShownAt < 1000)) return
            // the user went somewhere else: stop the countdown
            removeOverlay()
        }

        if (pkg == LaunchGate.passedPackage) return
        if (isNeutral(pkg)) return
        if (pkg == packageName) {
            // the launcher: the passed app counts down again next time, unless it is being opened right now
            if (now - LaunchGate.passedAt > 2000) LaunchGate.passedPackage = null
            return
        }
        LaunchGate.passedPackage = null

        if (needsCountdown(pkg)) showOverlay(pkg)
    }

    // allowed apps never wait here
    private fun needsCountdown(pkg: String): Boolean =
        prefs.allowlistMode && !prefs.allowedApps.contains(pkg) && !isExempt(pkg)

    // Chrome, Samsung Internet, Firefox, ... show in-app browser pages in a "CustomTab" activity
    private fun isCustomTab(className: String): Boolean = className.contains("CustomTab", ignoreCase = true)

    // windows that show up on top of apps or come from the system: they never start or stop a countdown
    private fun isNeutral(pkg: String): Boolean =
        pkg in NEUTRAL_PACKAGES || isKeyboard(pkg) || (pkg != packageName && !isLaunchable(pkg))

    private fun isKeyboard(pkg: String): Boolean {
        val ime = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
        return ime != null && ime.substringBefore('/') == pkg
    }

    // apps that must never wait, so the phone stays usable
    private fun isExempt(pkg: String): Boolean {
        if (pkg == packageName || pkg in ALWAYS_ALLOWED || isKeyboard(pkg)) return true

        // other launchers, so switching the default home app keeps working
        if (pkg in getHomeAppPackages(this)) return true

        // phone calls
        try {
            val telecom = getSystemService(Context.TELECOM_SERVICE) as TelecomManager
            if (telecom.defaultDialerPackage == pkg) return true
        } catch (_: Exception) { }

        // system components without a launcher icon (permission dialogs, share sheets, ...)
        return !isLaunchable(pkg)
    }

    private val launchableCache = HashMap<String, Boolean>()

    // has a launcher icon in any profile; apps installed only in Secure Folder count as well
    private fun isLaunchable(pkg: String): Boolean = launchableCache.getOrPut(pkg) {
        if (packageManager.getLaunchIntentForPackage(pkg) != null) return@getOrPut true
        try {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(pkg)
            @Suppress("DEPRECATION")
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N)
                PackageManager.MATCH_UNINSTALLED_PACKAGES else PackageManager.GET_UNINSTALLED_PACKAGES
            packageManager.queryIntentActivities(intent, flags).isNotEmpty()
        } catch (_: Exception) {
            false
        }
    }

    private fun appLabel(pkg: String): String {
        prefs.getAppAlias(pkg).takeIf { it.isNotEmpty() }?.let { return it }
        try {
            val launcherApps = getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps
            val userManager = getSystemService(Context.USER_SERVICE) as UserManager
            for (user in userManager.userProfiles) {
                launcherApps.getActivityList(pkg, user).firstOrNull()?.let { return it.label.toString() }
            }
            @Suppress("DEPRECATION")
            val info = packageManager.getApplicationInfo(pkg, PackageManager.GET_UNINSTALLED_PACKAGES)
            return packageManager.getApplicationLabel(info).toString()
        } catch (_: Exception) {
            return pkg
        }
    }

    /** Full screen view of the countdown; its own class so its window events can be recognised. */
    private class CountdownOverlay(context: Context, private val onBack: () -> Unit) : FrameLayout(context) {
        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                if (event.action == KeyEvent.ACTION_UP) onBack()
                return true
            }
            return super.dispatchKeyEvent(event)
        }
    }

    private var overlayView: View? = null
    private var overlayPackage: String? = null
    private var overlayShownAt = 0L
    private var overlayRunnable: Runnable? = null

    private fun showOverlay(pkg: String) {
        removeOverlay()
        val windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager

        val dark = when (prefs.appTheme) {
            Constants.Theme.Dark -> true
            Constants.Theme.Light -> false
            Constants.Theme.System ->
                (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        }
        val background = if (dark) Color.BLACK else Color.WHITE
        val foreground = if (dark) Color.WHITE else Color.BLACK

        val name = TextView(this).apply {
            text = appLabel(pkg)
            textSize = 24f
            setTextColor(foreground)
            gravity = Gravity.CENTER
        }
        val count = TextView(this).apply {
            textSize = 72f
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            setTextColor(foreground)
            gravity = Gravity.CENTER
        }
        val cancel = TextView(this).apply {
            text = getString(R.string.launch_delay_cancel)
            textSize = 16f
            isAllCaps = true
            setTextColor(foreground)
            val padding = dp2px(resources, 16)
            setPadding(padding, padding, padding, padding)
            setOnClickListener { cancelOverlay() }
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(name)
            addView(count, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp2px(resources, 16) })
            addView(cancel, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp2px(resources, 32) })
        }
        val root = CountdownOverlay(this) { cancelOverlay() }.apply {
            setBackgroundColor(background)
            isClickable = true // swallow touches meant for the app underneath
            isFocusable = true
            isFocusableInTouchMode = true
            addView(column, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER
            ))
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.OPAQUE
        )
        try {
            windowManager.addView(root, params)
        } catch (_: Exception) {
            return
        }
        root.requestFocus()
        overlayView = root
        overlayPackage = pkg
        overlayShownAt = SystemClock.elapsedRealtime()

        var secondsLeft = Constants.LAUNCH_DELAY_SECONDS
        val runnable = object : Runnable {
            override fun run() {
                if (secondsLeft <= 0) {
                    // countdown done: the app may be used until the user leaves it
                    LaunchGate.passedPackage = pkg
                    LaunchGate.passedAt = SystemClock.elapsedRealtime()
                    removeOverlay()
                    return
                }
                count.text = secondsLeft.toString()
                secondsLeft--
                handler.postDelayed(this, 1000)
            }
        }
        overlayRunnable = runnable
        runnable.run()
    }

    private fun removeOverlay() {
        overlayRunnable?.let { handler.removeCallbacks(it) }
        overlayRunnable = null
        overlayPackage = null
        overlayView?.let {
            try {
                (getSystemService(Context.WINDOW_SERVICE) as WindowManager).removeView(it)
            } catch (_: Exception) { }
        }
        overlayView = null
    }

    private fun cancelOverlay() {
        removeOverlay()
        performGlobalAction(GLOBAL_ACTION_HOME)
    }

    // ---------- sleep apps that are not allowed ----------

    // Regular apps cannot force-stop other apps, but they may stop their background processes.
    // Apps the user is looking at and running foreground services (music, navigation) are not affected.
    private fun sleepNotAllowedApps() {
        if (!prefs.sleepOtherApps) return
        val allowed = prefs.allowedApps
        if (allowed.isEmpty()) return

        sleepExecutor.execute {
            try {
                val launcherApps = getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps
                launcherApps.getActivityList(null, Process.myUserHandle())
                    .map { it.applicationInfo.packageName }
                    .toSet()
                    .filter { !allowed.contains(it) && !isExempt(it) }
                    .forEach { sleepApp(it) }
            } catch (_: Exception) { }
        }
    }

    private fun sleepApp(pkg: String) {
        try {
            val activityManager = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            activityManager.killBackgroundProcesses(pkg)
        } catch (_: Exception) { }
    }

    // ---------- usage alert ----------

    fun restartUsageTimer() {
        val power = getSystemService(Context.POWER_SERVICE) as PowerManager
        if (power.isInteractive && !isKeyguardLocked()) startUsageTimer() else stopUsageTimer()
    }

    private fun startUsageTimer() {
        handler.removeCallbacks(usageRunnable)
        usageStart = SystemClock.elapsedRealtime()
        val minutes = prefs.usageAlertMinutes
        if (minutes > 0) handler.postDelayed(usageRunnable, minutes * 60_000L)
    }

    private fun stopUsageTimer() {
        handler.removeCallbacks(usageRunnable)
    }

    private fun isKeyguardLocked(): Boolean {
        val keyguard = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        return keyguard.isKeyguardLocked
    }

    private fun sendUsageNotification(usedMinutes: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                USAGE_CHANNEL_ID,
                getString(R.string.usage_alert_channel),
                NotificationManager.IMPORTANCE_HIGH
            )
            manager.createNotificationChannel(channel)
        }

        val notification = NotificationCompat.Builder(this, USAGE_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_timer)
            .setContentTitle(getString(R.string.usage_alert_title))
            .setContentText(getString(R.string.usage_alert_message, usedMinutes))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .build()

        try {
            NotificationManagerCompat.from(this).notify(USAGE_NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            // notification permission not granted
        }
    }

    override fun onInterrupt() { }

    companion object {
        private const val USAGE_CHANNEL_ID = "usage_alert"
        private const val USAGE_NOTIFICATION_ID = 1001

        private val NEUTRAL_PACKAGES = setOf("android", "com.android.systemui")

        private val ALWAYS_ALLOWED = setOf(
            "android",
            "com.android.systemui",
            "com.android.phone",
            "com.android.server.telecom",
            "com.android.emergency",
        )

        private var instance: WeakReference<ActionService> = WeakReference(null)

        fun instance(): ActionService? {
            return instance.get()
        }
    }
}
