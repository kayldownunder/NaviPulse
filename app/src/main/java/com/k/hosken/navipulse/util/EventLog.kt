package com.k.hosken.navipulse.util

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * A plain-text diary of what NaviPulse did during trips: started, resumed, Stop pressed,
 * Android closing the app (and why), GPS gaps. Added 8 Dec 2026 after a boat trip ended by
 * itself 18 seconds in and nothing on the phone could say why. Settings > Share trip log
 * sends it. Kept small: the oldest half is dropped once it passes [MAX_BYTES].
 */
object EventLog {
    private const val FILE_NAME = "events.log"
    private const val MAX_BYTES = 256 * 1024
    private const val PREFS = "event_log"
    private const val KEY_LAST_EXIT_CHECK = "last_exit_check"

    private val lock = Any()
    private val timeFormat = SimpleDateFormat("d MMM HH:mm:ss", Locale.US)

    private fun file(context: Context) = File(context.applicationContext.filesDir, FILE_NAME)

    fun add(context: Context, message: String) {
        try {
            synchronized(lock) {
                val f = file(context)
                f.appendText("${timeFormat.format(Date())}  $message\n")
                if (f.length() > MAX_BYTES) {
                    val text = f.readText()
                    f.writeText(text.substring(text.indexOf('\n', text.length / 2) + 1))
                }
            }
        } catch (e: Exception) {
            // A diary must never be the thing that breaks a trip.
        }
    }

    fun read(context: Context): String = synchronized(lock) {
        file(context).takeIf { it.exists() }?.readText().orEmpty()
    }

    /** "battery Unrestricted" or "battery Optimised": Samsung closes optimised apps sooner. */
    fun batteryState(context: Context): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return "battery n/a"
        val pm = context.getSystemService(PowerManager::class.java)
        return if (pm.isIgnoringBatteryOptimizations(context.packageName)) "battery Unrestricted" else "battery Optimised"
    }

    /**
     * Writes down every time Android closed NaviPulse since the last check, with Android's
     * own reason (closed by user, low memory, crash...). Called when the app or the trip
     * service starts.
     */
    fun recordAppExits(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        try {
            val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val lastCheck = prefs.getLong(KEY_LAST_EXIT_CHECK, 0L)
            val am = context.getSystemService(ActivityManager::class.java)
            val exits = am.getHistoricalProcessExitReasons(context.packageName, 0, 20)
                .filter { it.timestamp > lastCheck }
                .sortedBy { it.timestamp }
            for (exit in exits) {
                val desc = exit.description?.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
                add(
                    context,
                    "Android closed NaviPulse at ${timeFormat.format(Date(exit.timestamp))}: " +
                        "${exitReason(exit.reason)}$desc, was ${importance(exit.importance)}"
                )
            }
            prefs.edit().putLong(KEY_LAST_EXIT_CHECK, System.currentTimeMillis()).apply()
        } catch (e: Exception) {
            add(context, "Couldn't read Android's close reasons: ${e.javaClass.simpleName}")
        }
    }

    private fun exitReason(reason: Int): String = when (reason) {
        ApplicationExitInfo.REASON_USER_REQUESTED -> "closed by the user (swiped away or force stopped)"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "low memory"
        ApplicationExitInfo.REASON_CRASH -> "CRASH"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "CRASH (native)"
        ApplicationExitInfo.REASON_ANR -> "not responding"
        ApplicationExitInfo.REASON_EXIT_SELF -> "closed itself"
        ApplicationExitInfo.REASON_SIGNALED -> "killed by the system"
        ApplicationExitInfo.REASON_OTHER -> "closed by the system (battery/memory manager)"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "using too much battery"
        ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "a permission was changed"
        ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "something it needed stopped"
        ApplicationExitInfo.REASON_USER_STOPPED -> "user stopped it"
        ApplicationExitInfo.REASON_PACKAGE_UPDATED -> "NaviPulse was updated"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "failed to start"
        else -> "reason $reason"
    }

    private fun importance(importance: Int): String = when {
        importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND -> "on screen"
        importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE -> "logging a trip in the background"
        importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_SERVICE -> "running in the background"
        else -> "idle in the background (no trip)"
    }

    /** Opens Android's share sheet with the log as a text file (email, Messages, Drive...). */
    fun share(context: Context) {
        add(context, "Log shared (${batteryState(context)})")
        val shareFile = File(context.cacheDir, "NaviPulse trip log.txt")
        shareFile.writeText(read(context))
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", shareFile)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "NaviPulse trip log")
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Share trip log"))
    }
}
