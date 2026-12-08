package com.jarvis.assistant

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

object Reminders {
    fun schedule(ctx: Context, atMs: Long, text: String, cmd: String, daily: Boolean) {
        val i = Intent(ctx, ReminderReceiver::class.java)
            .putExtra("text", text).putExtra("cmd", cmd).putExtra("daily", daily).putExtra("t", atMs)
        val id = (atMs % 100000000L).toInt()
        val pi = PendingIntent.getBroadcast(ctx, id, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi)
    }
}

/** Fires reminders and scheduled commands ("at 7 am open YouTube"). */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val text = i.getStringExtra("text") ?: ""
        val cmd = i.getStringExtra("cmd") ?: ""
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel("jarvis_alerts", "JARVIS reminders", NotificationManager.IMPORTANCE_HIGH))
        nm.notify(
            (System.currentTimeMillis() % 100000L).toInt() + 10,
            Notification.Builder(c, "jarvis_alerts").setContentTitle("JARVIS").setContentText(text)
                .setSmallIcon(android.R.drawable.ic_popup_reminder).setAutoCancel(true).build()
        )
        val s = JarvisService.instance
        if (s != null) {
            if (text.isNotBlank()) s.say(text)
            if (cmd.isNotBlank()) s.handle(cmd)
        }
        if (i.getBooleanExtra("daily", false)) {
            Reminders.schedule(c, i.getLongExtra("t", System.currentTimeMillis()) + 86400000L, text, cmd, true)
        }
    }
}
