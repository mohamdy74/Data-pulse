package com.datapulse.app.router

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.datapulse.app.R
import java.util.concurrent.TimeUnit

/**
 * Local reminder to disable Guest Wi-Fi or revert temporary settings after X hours.
 */
class GuestReminderWorker(
    context: Context,
    params: WorkerParameters,
) : Worker(context, params) {

    override fun doWork(): Result {
        val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Guest Wi-Fi reminder",
                    NotificationManager.IMPORTANCE_DEFAULT,
                )
            )
        }
        val title = applicationContext.getString(R.string.guest_timer_title)
        val body = applicationContext.getString(R.string.guest_timer_notif_body)
        val notif = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .build()
        runCatching { nm.notify(NOTIF_ID, notif) }
        GuestReminderStore.clearDeadline(applicationContext)
        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "datapulse_guest_reminder"
        private const val CHANNEL_ID = "datapulse_guest_timer"
        private const val NOTIF_ID = 4205

        fun schedule(context: Context, hours: Int) {
            val req = OneTimeWorkRequestBuilder<GuestReminderWorker>()
                .setInitialDelay(hours.toLong().coerceIn(1L, 24L), TimeUnit.HOURS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                req,
            )
            GuestReminderStore.saveDeadline(context, System.currentTimeMillis() + hours * 3_600_000L)
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
            GuestReminderStore.clearDeadline(context)
        }
    }
}

object GuestReminderStore {
    private const val PREFS = "guest_timer"
    private const val KEY_END = "end_ms"

    fun saveDeadline(context: Context, endMs: Long) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong(KEY_END, endMs).apply()
    }

    fun deadlineMs(context: Context): Long {
        val end = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(KEY_END, 0L)
        return if (end > System.currentTimeMillis()) end else 0L
    }

    fun clearDeadline(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY_END).apply()
    }
}
