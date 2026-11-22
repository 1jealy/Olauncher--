package app.olaunchercf.helper

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import android.provider.Settings
import app.olaunchercf.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Calendar

/** Today's screen time, from the system usage statistics (needs "Usage access"). */
object ScreenTime {

    fun hasPermission(context: Context): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun openPermissionSettings(context: Context) {
        try {
            context.startActivity(
                Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (_: Exception) { }
    }

    /**
     * Time spent in apps since midnight, not counting this launcher.
     * Built from foreground/background events, like the system's digital wellbeing.
     */
    suspend fun todayMillis(context: Context): Long? = withContext(Dispatchers.IO) {
        if (!hasPermission(context)) return@withContext null
        val manager = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager

        val start = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val now = System.currentTimeMillis()

        val events = manager.queryEvents(start, now) ?: return@withContext null
        val event = UsageEvents.Event()
        val openSince = HashMap<String, Long>() // package -> time it came to the foreground
        var total = 0L

        fun close(pkg: String, time: Long) {
            openSince.remove(pkg)?.let { total += (time - it).coerceAtLeast(0) }
        }

        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            val pkg = event.packageName ?: continue
            when (event.eventType) {
                UsageEvents.Event.MOVE_TO_FOREGROUND -> {
                    if (pkg != context.packageName && !openSince.containsKey(pkg)) openSince[pkg] = event.timeStamp
                }
                UsageEvents.Event.MOVE_TO_BACKGROUND -> close(pkg, event.timeStamp)
                SCREEN_NON_INTERACTIVE, DEVICE_SHUTDOWN ->
                    openSince.keys.toList().forEach { close(it, event.timeStamp) }
            }
        }
        // apps still open right now
        openSince.keys.toList().forEach { close(it, now) }
        total
    }

    fun format(context: Context, millis: Long): String {
        val minutes = millis / 60_000L
        val hours = minutes / 60
        val rest = minutes % 60
        return if (hours > 0) context.getString(R.string.screen_time_hours, hours, rest)
        else context.getString(R.string.screen_time_minutes, rest)
    }

    // UsageEvents.Event constants added in Android 9 and 10; the values are fixed
    private const val SCREEN_NON_INTERACTIVE = 16
    private const val DEVICE_SHUTDOWN = 26
}
