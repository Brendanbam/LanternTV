package tv.lantern

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

const val EXTRA_REMIND_TITLE = "lantern_remind_title"
const val EXTRA_REMIND_NETWORK = "lantern_remind_network"
const val EXTRA_REMIND_KEY = "lantern_remind_key"
private const val REMIND_CHANNEL_ID = "lantern_games"

object GameReminderManager {
    fun ensureChannel(ctx: Context) {
        val mgr = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (mgr.getNotificationChannel(REMIND_CHANNEL_ID) == null) {
            mgr.createNotificationChannel(
                NotificationChannel(
                    REMIND_CHANNEL_ID,
                    "Game Reminders",
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply { description = "Alerts 5 minutes before your scheduled games start." }
            )
        }
    }

    fun reminderKey(name: String, startMs: Long): String = "remind_${name}_${startMs / 60000L}"

    fun isReminded(p: Playback, name: String, startMs: Long): Boolean =
        p.flag(reminderKey(name, startMs))

    fun toggle(
        ctx: Context,
        p: Playback,
        name: String,
        network: String,
        startMs: Long,
    ): Boolean {
        val key = reminderKey(name, startMs)
        val currentlySet = p.flag(key)
        val alarmMgr = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        val intent =
            Intent(ctx, GameReminderReceiver::class.java)
                .putExtra(EXTRA_REMIND_TITLE, name)
                .putExtra(EXTRA_REMIND_NETWORK, network)
                .putExtra(EXTRA_REMIND_KEY, key)
        val reqCode = key.hashCode()
        val pi =
            PendingIntent.getBroadcast(
                ctx,
                reqCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        if (currentlySet) {
            checkNotNull(alarmMgr).cancel(pi)
            p.save(key, false)
            return false
        }
        ensureChannel(ctx)
        val now = System.currentTimeMillis()
        val triggerAt =
            if (startMs - 5 * 60_000L > now + 5_000L) startMs - 5 * 60_000L
            else now + 5_000L
        val notifications = checkNotNull(ctx.getSystemService(NotificationManager::class.java))
        check(hasNotificationPermission(ctx) && notifications.areNotificationsEnabled())
        check(checkNotNull(notifications.getNotificationChannel(REMIND_CHANNEL_ID)).importance != NotificationManager.IMPORTANCE_NONE)
        checkNotNull(alarmMgr).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
        p.save(key, true)
        return true
    }

    fun hasNotificationPermission(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
}

class GameReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val title = intent.getStringExtra(EXTRA_REMIND_TITLE).orEmpty().ifBlank { "Game Starting Soon" }
        val network = intent.getStringExtra(EXTRA_REMIND_NETWORK).orEmpty()
        val key = intent.getStringExtra(EXTRA_REMIND_KEY).orEmpty()
        if (key.isNotBlank()) {
            context.getSharedPreferences("lantern", 0).edit().remove(key).apply()
        }
        if (!GameReminderManager.hasNotificationPermission(context)) return
        GameReminderManager.ensureChannel(context)
        val tapIntent =
            Intent(context, Main::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(EXTRA_REMIND_TITLE, title)
                .putExtra(EXTRA_REMIND_NETWORK, network)
        val tapPi =
            PendingIntent.getActivity(
                context,
                title.hashCode(),
                tapIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        val body =
            if (network.isNotBlank()) "Tip-off / Kickoff soon on $network · Tap to watch"
            else "Starting soon · Tap to open Lantern TV"
        val notif =
            NotificationCompat.Builder(context, REMIND_CHANNEL_ID)
                .setSmallIcon(R.drawable.lantern)
                .setContentTitle(title)
                .setContentText(body)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(tapPi)
                .build()
        val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        mgr?.notify(title.hashCode(), notif)
    }
}
