package com.nudge.app

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import java.time.ZoneId

/**
 * A single exact alarm for the next alert across all reminders. Each time it fires, everything that
 * came due since the last check is posted, grouped by time, and the following alarm is set.
 */
object Alarms {
    private const val CHANNEL = "reminders"
    private const val RINGING = "alarm"
    private const val KEYS = "keys"

    private fun prefs(c: Context) = c.getSharedPreferences("alarms", Context.MODE_PRIVATE)
    private fun manager(c: Context) = c.getSystemService(NotificationManager::class.java)

    fun canBeExact(c: Context) =
        Build.VERSION.SDK_INT < 31 || c.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    /** Call after any change, on boot, and when the clock or time zone changes. */
    fun refresh(c: Context) {
        tick(c)
        val data = Store.load(c)
        // Remove notifications whose items have all been dealt with.
        manager(c).activeNotifications.forEach { n ->
            val keys = n.notification.extras.getStringArray(KEYS) ?: return@forEach
            val done = keys.map(Key::parse).all { k ->
                k in data.log || k in data.snoozes && data.snoozes.getValue(k) > System.currentTimeMillis() ||
                    data.reminders.none { it.id == k.id && !it.paused }
            }
            if (done) manager(c).cancel(n.id)
        }
    }

    private fun tick(c: Context) {
        val data = Store.load(c)
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        // min(): a clock moved backwards must not silence alerts
        val last = minOf(prefs(c).getLong("last", now), now)
        data.dueBetween(last, now, zone).groupBy { it.due }.forEach { (due, group) -> post(c, (due / 60_000).toInt(), group) }
        prefs(c).edit().putLong("last", now).apply()

        val am = c.getSystemService(AlarmManager::class.java)
        val fire = PendingIntent.getBroadcast(c, 0, Intent(c, AlarmReceiver::class.java), FLAGS)
        val next = data.nextAlert(now, zone)
        if (next == null) am.cancel(fire)
        else if (canBeExact(c)) am.setAlarmClock(AlarmManager.AlarmClockInfo(next, open(c)), fire)
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, fire)
    }

    private const val FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

    private fun open(c: Context) = PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), FLAGS)

    private fun builder(c: Context, ring: Boolean = false): Notification.Builder {
        val channel = NotificationChannel(if (ring) RINGING else CHANNEL, if (ring) "Alarm reminders" else "Reminders", NotificationManager.IMPORTANCE_HIGH)
        if (ring) {
            channel.setSound(
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build(),
            )
            channel.enableVibration(true)
            channel.vibrationPattern = longArrayOf(0, 600, 400)
        }
        manager(c).createNotificationChannel(channel)
        return Notification.Builder(c, channel.id).setSmallIcon(R.drawable.ic_pill).setColor(0xFF17324D.toInt())
            .setContentIntent(open(c)).setAutoCancel(true)
            .setCategory(if (ring) Notification.CATEGORY_ALARM else Notification.CATEGORY_REMINDER)
    }

    private fun post(c: Context, id: Int, group: List<Occurrence>) {
        val hide = Store.data.hideNames
        val keys = group.map { it.key.toString() }.toTypedArray()
        val lines = group.map { listOf(it.reminder.name, it.reminder.detail).filter(String::isNotBlank).joinToString(", ") }
        val title = if (hide) "Time for your reminder" else group.singleOrNull()?.reminder?.name ?: "${group.size} reminders"
        val text = if (hide) "Open Nudge to see it" else group.singleOrNull()?.reminder?.detail ?: lines.joinToString(" · ")
        fun action(label: String, what: String) = Notification.Action.Builder(
            null, label,
            PendingIntent.getBroadcast(
                c, 0,
                Intent(c, ActionReceiver::class.java).setAction(what).setData(android.net.Uri.parse("nudge://$what/$id")).putExtra(KEYS, keys),
                FLAGS,
            ),
        ).build()
        val done = if (group.all { it.reminder.kind.isPill }) "Taken" else "Done"
        val ring = group.any { it.reminder.alarm }
        val b = builder(c, ring).setContentTitle(title).setContentText(text)
            .addAction(action(done, "taken")).addAction(action("Snooze ${Store.data.snoozeMinutes}m", "snooze")).addAction(action("Skip", "skip"))
        if (!hide) b.setStyle(Notification.BigTextStyle().bigText(lines.joinToString("\n")))
        b.addExtras(android.os.Bundle().apply { putStringArray(KEYS, keys) })
        // insistent: the sound repeats until the notification is answered or the shade is opened
        manager(c).notify(id, b.build().apply { if (ring) flags = flags or Notification.FLAG_INSISTENT })
    }

    /** The alarm tone belongs to the system's channel settings; the channel must exist before they can be opened. */
    fun alarmChannel(c: Context): String { builder(c, ring = true); return RINGING }

    fun test(c: Context) = manager(c).notify(1, builder(c).setContentTitle("Test notification").setContentText("Alerts are working.").build())

    fun act(c: Context, intent: Intent) {
        val keys = intent.getStringArrayExtra(KEYS)?.map(Key::parse) ?: return
        val now = System.currentTimeMillis()
        Store.update(c) {
            when (intent.action) {
                "taken" -> it.mark(keys, Status.TAKEN, now)
                "skip" -> it.mark(keys, Status.SKIPPED, now)
                else -> it.snooze(keys, now)
            }
        }
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Alarms.refresh(context)
}

class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Alarms.act(context, intent)
}

/** Boot, app update, clock or time zone change, exact-alarm permission granted. */
class SystemReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Alarms.refresh(context)
}
