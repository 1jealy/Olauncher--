package app.olaunchercf.helper

/**
 * Shared between the launcher UI and [ActionService]: the app whose launch countdown is done.
 * It may stay open without another countdown until the user leaves it.
 */
object LaunchGate {
    @Volatile
    var passedPackage: String? = null

    // SystemClock.elapsedRealtime() when [passedPackage] was set
    @Volatile
    var passedAt: Long = 0L
}
