package com.supernova.launcher.notification

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import com.supernova.launcher.R
import com.supernova.launcher.TrialReceiver
import com.supernova.launcher.data.TrialStore

// Quiet ongoing notification while a scene/context Test is live: Revert or
// Keep from the shade; AlarmManager fires EXPIRE for the timed wipe.
object TrialNotification {

    const val CHANNEL_ID = "scene_trial"
    const val NOTIFICATION_ID = 0x71A1
    private const val REQ_REVERT = 0x71A2
    private const val REQ_KEEP = 0x71A3
    private const val REQ_EXPIRE = 0x71A4
    private const val REQ_OPEN = 0x71A5

    const val ACTION_REVERT = "com.supernova.launcher.trial.REVERT"
    const val ACTION_KEEP = "com.supernova.launcher.trial.KEEP"
    const val ACTION_EXPIRE = "com.supernova.launcher.trial.EXPIRE"

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.trial_channel),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = context.getString(R.string.trial_channel_desc)
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
        }
        manager.createNotificationChannel(channel)
    }

    fun post(context: Context, active: TrialStore.Active): Boolean {
        val app = context.applicationContext
        // The two-minute timer is what guarantees a Test reverts even when
        // the shade notification cannot post (notifications denied, or no
        // launch intent): arm it before any early return.
        scheduleExpire(app, active.expiresAt)
        val manager = context.getSystemService(NotificationManager::class.java)
            ?.takeIf { it.areNotificationsEnabled() } ?: return false
        ensureChannel(context)
        val open = PendingIntent.getActivity(
            app,
            REQ_OPEN,
            app.packageManager.getLaunchIntentForPackage(app.packageName)
                ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                ?: return false,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val revert = actionPending(app, ACTION_REVERT, REQ_REVERT)
        val keep = actionPending(app, ACTION_KEEP, REQ_KEEP)
        val title = when (active.kind) {
            TrialStore.Kind.SCENE -> context.getString(R.string.trial_scene_title, active.label)
            TrialStore.Kind.CONTEXT -> context.getString(R.string.trial_context_title, active.label)
        }
        val notification = Notification.Builder(app, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_menu_notification)
            .setContentTitle(title)
            .setContentText(context.getString(R.string.trial_body))
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .addAction(0, context.getString(R.string.trial_revert), revert)
            .addAction(0, context.getString(R.string.trial_keep), keep)
            .build()
        manager.notify(NOTIFICATION_ID, notification)
        return true
    }

    fun cancel(context: Context) {
        context.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
        cancelExpire(context.applicationContext)
    }

    private fun actionPending(context: Context, action: String, requestCode: Int): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            requestCode,
            Intent(context, TrialReceiver::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun scheduleExpire(context: Context, expiresAt: Long) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val triggerAt = SystemClock.elapsedRealtime() +
            (expiresAt - System.currentTimeMillis()).coerceAtLeast(1_000L)
        val pi = PendingIntent.getBroadcast(
            context,
            REQ_EXPIRE,
            Intent(context, TrialReceiver::class.java).setAction(ACTION_EXPIRE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        // Inexact is enough for a two-minute preview; avoids SCHEDULE_EXACT_ALARM.
        am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi)
    }

    private fun cancelExpire(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(
            context,
            REQ_EXPIRE,
            Intent(context, TrialReceiver::class.java).setAction(ACTION_EXPIRE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        am.cancel(pi)
    }
}
