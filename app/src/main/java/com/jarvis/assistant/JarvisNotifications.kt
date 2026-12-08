package com.jarvis.assistant

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/** Reads incoming notifications (WhatsApp, Instagram, SMS...) so JARVIS can read, summarise and clear them. */
class JarvisNotifications : NotificationListenerService() {
    class Item(val pkg: String, val app: String, val title: String, val text: String)

    companion object {
        @Volatile var instance: JarvisNotifications? = null
        private val recent = ArrayList<Item>()

        fun snapshot(): List<Item> = synchronized(recent) { ArrayList(recent) }
        fun clear() { synchronized(recent) { recent.clear() } }

        fun filter(app: String): List<Item> = snapshot().filter {
            when (app) {
                "whatsapp" -> it.pkg.startsWith("com.whatsapp")
                "instagram" -> it.pkg.contains("instagram")
                "sms" -> it.pkg.contains("messaging") || it.pkg.contains("mms") || it.pkg.contains("sms")
                else -> true
            }
        }

        fun important(pkg: String) = pkg.startsWith("com.whatsapp") || pkg.contains("instagram") ||
            pkg.contains("messaging") || pkg.contains("mms") || pkg.contains("sms") || pkg.contains("dialer")
    }

    override fun onListenerConnected() { instance = this }
    override fun onListenerDisconnected() { instance = null }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName || sbn.isOngoing) return
        val n = sbn.notification
        if ((n.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return
        val ex = n.extras
        val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: ""
        val text = ex.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""
        if (title.isBlank() && text.isBlank()) return
        val app = try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(sbn.packageName, 0)).toString()
        } catch (e: Exception) { sbn.packageName }
        synchronized(recent) {
            recent.add(0, Item(sbn.packageName, app, title, text))
            while (recent.size > 40) recent.removeAt(recent.size - 1)
        }
        if (Memory(this).flag("alerts") && important(sbn.packageName)) {
            JarvisService.instance?.say("$app: $title. $text")
        }
    }
}
