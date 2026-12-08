package com.jarvis.assistant

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.AlarmClock
import android.provider.CallLog
import android.provider.ContactsContract
import android.provider.Settings
import android.telecom.TelecomManager
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Runs actions on the phone. Restricted things (Wi-Fi, Bluetooth, WhatsApp send...) go through the Accessibility service. */
class Executor(
    private val ctx: Context,
    private val mem: Memory,
    private val say: (String) -> Unit,
    private val stopSpeech: () -> Unit,
    private val sleep: () -> Unit
) {
    private val main = Handler(Looper.getMainLooper())
    private val acc: JarvisAccessibility? get() = JarvisAccessibility.instance
    var dictation = false
    private var auto = false
    private val scroller = object : Runnable {
        override fun run() { if (auto) { acc?.scroll("down"); main.postDelayed(this, 4000) } }
    }
    private val needsAcc = setOf(
        "read_screen", "scroll", "auto_scroll", "swipe", "tap", "long_press", "double_tap", "zoom", "back", "home",
        "recents", "screenshot", "screen_record", "type", "delete", "replace", "edit", "close_app", "switch_app"
    )

    private fun t(en: String, ta: String) = mem.tr(en, ta)
    private fun go(i: Intent) { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }

    fun runAll(list: List<Act>) {
        var d = 0L
        for (a in list) { main.postDelayed({ perform(a) }, d); d += gap(a.name) }
    }

    private fun gap(n: String): Long = when (n) {
        "whatsapp_send" -> 6000L
        "open_app", "whatsapp_chat", "whatsapp_search", "call", "google", "youtube" -> 3500L
        "wifi", "bluetooth", "mobile_data", "airplane", "location" -> 4500L
        "close_app", "switch_app", "screen_record" -> 3000L
        else -> 1500L
    }

    fun perform(a: Act) {
        val x = a.a
        if (a.name in needsAcc && acc == null) {
            say(t("Please turn on my Accessibility access first.", "முதலில் என் Accessibility access ஆன் பண்ணுங்க."))
            return
        }
        try {
            val on = x.optBoolean("on", true)
            val r: String? = when (a.name) {
                // phone settings
                "flashlight" -> { torch(on); t("Okay", "சரி") }
                "volume" -> { volume(x); null }
                "brightness" -> brightness(x)
                "battery" -> {
                    val b = battery()
                    val c = charging()
                    t("Battery is $b percent" + (if (c) ", charging" else ""), "பேட்டரி $b சதவீதம்" + (if (c) ", சார்ஜ் ஆகிறது" else ""))
                }
                "wifi" -> toggle(if (Build.VERSION.SDK_INT >= 29) Settings.Panel.ACTION_WIFI else Settings.ACTION_WIFI_SETTINGS, on, "Wi-Fi")
                "bluetooth" -> toggle(Settings.ACTION_BLUETOOTH_SETTINGS, on, null)
                "mobile_data" -> toggle(Settings.ACTION_DATA_ROAMING_SETTINGS, on, "Mobile data")
                "airplane" -> toggle(Settings.ACTION_AIRPLANE_MODE_SETTINGS, on, null)
                "location" -> toggle(Settings.ACTION_LOCATION_SOURCE_SETTINGS, on, null)
                // screen control
                "back" -> { acc?.back(); null }
                "home" -> { acc?.home(); null }
                "recents" -> { acc?.recents(); null }
                "screenshot" -> { acc?.screenshot(); null }
                "screen_record" -> { acc?.recordScreen(); t("Starting screen recording", "ஸ்கிரீன் ரெக்கார்டிங் தொடங்குகிறேன்") }
                "read_screen" -> {
                    val s = acc?.texts() ?: ""
                    if (s.isBlank()) t("Nothing readable on the screen", "திரையில் படிக்க எதுவும் இல்லை") else s.take(700)
                }
                "scroll" -> { acc?.scroll(x.optString("dir", "down")); null }
                "auto_scroll" -> {
                    auto = on
                    main.removeCallbacks(scroller)
                    if (auto) main.post(scroller)
                    if (auto) t("Auto scrolling", "ஆட்டோ ஸ்க்ரோல் ஆன்") else t("Auto scroll stopped", "ஆட்டோ ஸ்க்ரோல் நிறுத்தப்பட்டது")
                }
                "swipe" -> { acc?.swipe(x.optString("dir", "left")); null }
                "tap" -> tap(x.optString("text"))
                "long_press" -> { acc?.longPress(); null }
                "double_tap" -> { acc?.doubleTap(); null }
                "zoom" -> { acc?.zoom(x.optBoolean("in", true)); null }
                "stop" -> { auto = false; main.removeCallbacks(scroller); stopSpeech(); null }
                // typing
                "type" -> if (acc?.type(punct(x.optString("text"))) == true) null else t("Tap a text box first", "முதலில் டெக்ஸ்ட் பாக்ஸை தொடுங்கள்")
                "dictation" -> {
                    dictation = on
                    if (on) t("Typing mode on. Say stop typing to finish.", "டைப்பிங் மோடு ஆன். முடிக்க stop typing சொல்லுங்கள்.")
                    else t("Typing mode off", "டைப்பிங் மோடு ஆஃப்")
                }
                "delete" -> { acc?.delete(x.optString("what", "word")); null }
                "replace" -> { acc?.replace(x.optString("from"), x.optString("to")); null }
                "edit" -> { acc?.edit(x.optString("op")); null }
                // calls
                "call" -> call(x.optString("who"))
                "end_call", "reject_call" -> { if (Build.VERSION.SDK_INT >= 28) tele().endCall(); null }
                "answer_call" -> { tele().acceptRingingCall(); null }
                "speaker" -> {
                    if (acc != null) {
                        acc?.clickAny(listOf("Speaker", "ஸ்பீக்கர்"))
                    } else {
                        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                        am.isSpeakerphoneOn = on
                    }
                    null
                }
                "call_history" -> callHistory()
                // whatsapp
                "whatsapp_send" -> whatsapp(x.optString("who"), x.optString("text"), true)
                "whatsapp_chat" -> whatsapp(x.optString("who"), "", false)
                "whatsapp_search" -> {
                    openApp("whatsapp")
                    val q = x.optString("query")
                    main.postDelayed({
                        acc?.clickAny(listOf("Search", "தேடு"))
                        main.postDelayed({ acc?.type(q) }, 900)
                    }, 2800)
                    null
                }
                // apps
                "open_app" -> openApp(x.optString("name"))
                "close_app" -> { acc?.closeApp(); null }
                "switch_app" -> { acc?.switchApp(); null }
                "app_settings" -> appSettings(x.optString("name"))
                // notifications
                "read_notifications" -> readNotifs(x.optString("app"))
                "notification_summary" -> notifSummary()
                "clear_notifications" -> {
                    JarvisNotifications.instance?.cancelAllNotifications()
                    JarvisNotifications.clear()
                    t("Notifications cleared", "நோட்டிபிகேஷன்கள் அழிக்கப்பட்டன")
                }
                "important_alerts" -> {
                    mem.setFlag("alerts", on)
                    if (on) t("I will read out important notifications", "முக்கியமான நோட்டிபிகேஷன்களை படித்துக் காட்டுவேன்")
                    else t("Notification alerts off", "நோட்டிபிகேஷன் அலர்ட் ஆஃப்")
                }
                // memory
                "set_name" -> {
                    val n = x.optString("name").trim()
                    mem.put("name", n)
                    t("Nice to meet you, $n", "சரி $n, ஞாபகம் வச்சுக்கிறேன்")
                }
                "recall_name" -> {
                    val n = mem.s("name")
                    if (n.isBlank()) t("I don't know your name yet", "உங்கள் பெயர் எனக்கு இன்னும் தெரியாது") else t("Your name is $n", "உங்கள் பெயர் $n")
                }
                "remember" -> { mem.addFact(x.optString("text")); t("Got it, I will remember that", "சரி, ஞாபகம் வச்சுக்கிறேன்") }
                "recall" -> {
                    val f = mem.facts()
                    if (f.isEmpty()) t("I don't remember anything yet", "இன்னும் எதுவும் ஞாபகத்தில் இல்லை") else f.takeLast(5).joinToString(". ")
                }
                "set_city" -> { mem.put("city", x.optString("city")); t("City saved", "ஊர் சேமிக்கப்பட்டது") }
                "set_wake_word" -> { mem.put("wake", x.optString("word").lowercase()); t("Wake word changed", "வேக் வேர்ட் மாற்றிவிட்டேன்") }
                "set_language" -> { mem.put("lang", x.optString("lang", "ta-IN")); t("English it is", "தமிழ்லயே பேசலாம்") }
                "sleep" -> { sleep(); t("Going to sleep. Tap the orb to wake me.", "தூங்கப் போகிறேன். எழுப்ப ஆர்பை தொடுங்கள்.") }
                // automation
                "alarm" -> {
                    val h = x.optInt("hour")
                    val m = x.optInt("minute")
                    go(Intent(AlarmClock.ACTION_SET_ALARM)
                        .putExtra(AlarmClock.EXTRA_HOUR, h)
                        .putExtra(AlarmClock.EXTRA_MINUTES, m)
                        .putExtra(AlarmClock.EXTRA_MESSAGE, "JARVIS")
                        .putExtra(AlarmClock.EXTRA_SKIP_UI, true))
                    val hm = String.format("%02d:%02d", h, m)
                    t("Alarm set for $hm", "$hm க்கு அலாரம் வச்சாச்சு")
                }
                "timer" -> {
                    go(Intent(AlarmClock.ACTION_SET_TIMER)
                        .putExtra(AlarmClock.EXTRA_LENGTH, x.optInt("seconds", 60))
                        .putExtra(AlarmClock.EXTRA_SKIP_UI, true))
                    t("Timer started", "டைமர் ஆரம்பம்")
                }
                "reminder" -> reminder(x)
                "schedule_read" -> {
                    val s = mem.schedule()
                    if (s.isEmpty()) t("Your schedule is empty", "உங்கள் ஷெட்யூல் காலியாக உள்ளது") else s.joinToString(". ")
                }
                // internet
                "google" -> {
                    go(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(x.optString("q")))))
                    t("Searching Google", "கூகுளில் தேடுகிறேன்")
                }
                "youtube" -> youtube(x.optString("q"))
                "weather" -> { weather(x.optString("city").ifBlank { mem.s("city") }); null }
                "news" -> { news(); null }
                "time" -> t("It is " + SimpleDateFormat("h:mm a", Locale.ENGLISH).format(Date()), "இப்போது " + SimpleDateFormat("h:mm a", Locale.ENGLISH).format(Date()))
                "date" -> SimpleDateFormat("EEEE, d MMMM yyyy", Locale.ENGLISH).format(Date())
                else -> t("I don't know how to do " + a.name, "இதை எப்படி செய்வது என்று தெரியவில்லை")
            }
            if (!r.isNullOrBlank()) say(r)
        } catch (e: SecurityException) {
            say(t("I need a permission for that. Open the JARVIS app and grant permissions.", "இதற்கு அனுமதி வேண்டும். JARVIS ஆப்பில் permissions கொடுங்கள்."))
        } catch (e: Exception) {
            Bus.log("⚠ " + a.name + ": " + e.message)
            say(t("Sorry, that did not work.", "மன்னிக்கவும், அது வேலை செய்யவில்லை."))
        }
    }

    // ---------------- phone settings ----------------
    private fun torch(on: Boolean) {
        val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val id = cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true } ?: return
        cm.setTorchMode(id, on)
    }

    private fun volume(x: JSONObject) {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val lv = x.optInt("level", -1)
        val dir = x.optString("dir")
        when {
            lv >= 0 -> am.setStreamVolume(AudioManager.STREAM_MUSIC, lv * max / 100, AudioManager.FLAG_SHOW_UI)
            dir == "max" -> am.setStreamVolume(AudioManager.STREAM_MUSIC, max, AudioManager.FLAG_SHOW_UI)
            dir == "mute" -> am.setStreamVolume(AudioManager.STREAM_MUSIC, 0, AudioManager.FLAG_SHOW_UI)
            dir == "down" -> repeat(2) { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI) }
            else -> repeat(2) { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI) }
        }
    }

    private fun brightness(x: JSONObject): String? {
        if (!Settings.System.canWrite(ctx)) {
            go(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + ctx.packageName)))
            return t("Please allow modify system settings for me, then ask again.", "System settings மாற்ற அனுமதி கொடுங்கள், பிறகு மீண்டும் சொல்லுங்கள்.")
        }
        val cr = ctx.contentResolver
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        val cur = Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS, 128)
        val lv = x.optInt("level", -1)
        val dir = x.optString("dir")
        val n = when {
            lv >= 0 -> lv * 255 / 100
            dir == "down" -> cur - 60
            dir == "max" -> 255
            else -> cur + 60
        }
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, n.coerceIn(5, 255))
        return null
    }

    private fun battery(): Int {
        val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        return bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
    }

    private fun charging(): Boolean {
        val i = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val s = i?.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        return s == BatteryManager.BATTERY_STATUS_CHARGING || s == BatteryManager.BATTERY_STATUS_FULL
    }

    /** Android does not let apps flip these directly, so open the settings screen and click the switch with Accessibility. */
    private fun toggle(action: String, on: Boolean, label: String?): String? {
        go(Intent(action))
        val a = acc ?: return t("Settings opened. Turn on my Accessibility access so I can flip the switch.", "செட்டிங்ஸ் திறந்தேன். ஸ்விட்ச் மாற்ற Accessibility access ஆன் பண்ணுங்க.")
        main.postDelayed({
            val ok = a.flipSwitch(on, label)
            main.postDelayed({
                a.back()
                say(if (ok) t("Done", "முடிந்தது") else t("I could not find the switch", "ஸ்விட்ச் கிடைக்கவில்லை"))
            }, 700)
        }, 1800)
        return null
    }

    // ---------------- calls ----------------
    private fun tele() = ctx.getSystemService(Context.TELECOM_SERVICE) as TelecomManager

    fun findContact(name: String): String? {
        ctx.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " LIKE ?",
            arrayOf("%$name%"), null
        )?.use { if (it.moveToFirst()) return it.getString(0) }
        return null
    }

    private fun call(who: String): String? {
        val num = if (who.any { it.isLetter() }) findContact(who) else who.filter { it.isDigit() || it == '+' }
        if (num.isNullOrBlank()) return t("I could not find $who in contacts", "$who காண்டாக்ட்ஸில் கிடைக்கவில்லை")
        go(Intent(Intent.ACTION_CALL, Uri.parse("tel:" + Uri.encode(num))))
        return t("Calling $who", "$who க்கு அழைக்கிறேன்")
    }

    private fun callHistory(): String {
        val sb = StringBuilder()
        ctx.contentResolver.query(
            CallLog.Calls.CONTENT_URI,
            arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.CACHED_NAME, CallLog.Calls.TYPE),
            null, null, CallLog.Calls.DATE + " DESC"
        )?.use { c ->
            var n = 0
            while (c.moveToNext() && n < 5) {
                val who = c.getString(1) ?: c.getString(0) ?: "unknown"
                val type = when (c.getInt(2)) {
                    CallLog.Calls.MISSED_TYPE -> "missed"
                    CallLog.Calls.OUTGOING_TYPE -> "outgoing"
                    else -> "incoming"
                }
                sb.append(who).append(" ").append(type).append(". ")
                n++
            }
        }
        return if (sb.isEmpty()) t("No call history", "கால் ஹிஸ்டரி இல்லை") else sb.toString()
    }

    // ---------------- whatsapp ----------------
    private fun whatsapp(who: String, text: String, send: Boolean): String? {
        val raw = if (who.any { it.isLetter() }) findContact(who) else who
        var num = raw?.filter { it.isDigit() } ?: ""
        if (num.isEmpty()) return t("I could not find $who in contacts", "$who காண்டாக்ட்ஸில் கிடைக்கவில்லை")
        if (num.length == 10) num = mem.s("cc", "91") + num
        val url = "https://wa.me/" + num + (if (text.isNotBlank()) "?text=" + Uri.encode(text) else "")
        go(Intent(Intent.ACTION_VIEW, Uri.parse(url)).setPackage("com.whatsapp"))
        if (send && text.isNotBlank()) {
            main.postDelayed({
                val ok = acc?.clickAny(listOf("Send", "அனுப்பு")) == true
                say(if (ok) t("Message sent", "மெசேஜ் அனுப்பிட்டேன்") else t("I opened the chat, but could not press send", "சாட் திறந்தேன், ஆனா Send அழுத்த முடியலை"))
            }, 3500)
            return null
        }
        return t("Opening WhatsApp chat", "வாட்ஸ்அப் சாட் திறக்கிறேன்")
    }

    // ---------------- apps ----------------
    private val aliases = mapOf(
        "வாட்ஸ்அப்" to "whatsapp", "வாட்ஸப்" to "whatsapp", "யூடியூப்" to "youtube", "இன்ஸ்டாகிராம்" to "instagram",
        "கேமரா" to "camera", "கூகுள்" to "google", "மேப்ஸ்" to "maps", "கேலரி" to "gallery", "போன்" to "phone",
        "செட்டிங்ஸ்" to "settings", "குரோம்" to "chrome", "கால்குலேட்டர்" to "calculator", "மெசேஜ்" to "messages"
    )

    private fun findApp(name: String): Pair<String, String>? {
        val q0 = name.lowercase().trim()
        val q = aliases[q0] ?: q0
        val pm = ctx.packageManager
        val list = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        val hit = list.firstOrNull { it.loadLabel(pm).toString().lowercase() == q }
            ?: list.firstOrNull { it.loadLabel(pm).toString().lowercase().contains(q) }
            ?: return null
        return Pair(hit.loadLabel(pm).toString(), hit.activityInfo.packageName)
    }

    private fun openApp(name: String): String? {
        val app = findApp(name) ?: return t("I could not find $name", "$name ஆப் கிடைக்கவில்லை")
        val i = ctx.packageManager.getLaunchIntentForPackage(app.second) ?: return t("I could not open $name", "$name திறக்க முடியலை")
        go(i)
        mem.habit(app.first)
        return t("Opening " + app.first, app.first + " திறக்கிறேன்")
    }

    private fun appSettings(name: String): String? {
        val app = findApp(name) ?: return t("I could not find $name", "$name ஆப் கிடைக்கவில்லை")
        go(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + app.second)))
        return null
    }

    private fun tap(text: String): String? {
        val w = text.trim()
        if (w.isEmpty()) { acc?.tap(); return null }
        return if (acc?.clickAny(listOf(w)) == true) null else t("I could not find $w on the screen", "$w திரையில் கிடைக்கவில்லை")
    }

    // ---------------- notifications ----------------
    private fun readNotifs(app: String): String {
        if (JarvisNotifications.instance == null) return t("Please give notification access first.", "முதலில் Notification access கொடுங்கள்.")
        val items = JarvisNotifications.filter(app).take(5)
        if (items.isEmpty()) return t("No new notifications", "புதிய நோட்டிபிகேஷன் இல்லை")
        return items.joinToString(". ") { it.app + ": " + it.title + ". " + it.text }
    }

    private fun notifSummary(): String {
        if (JarvisNotifications.instance == null) return t("Please give notification access first.", "முதலில் Notification access கொடுங்கள்.")
        val items = JarvisNotifications.snapshot()
        if (items.isEmpty()) return t("No new notifications", "புதிய நோட்டிபிகேஷன் இல்லை")
        val g = items.groupBy { it.app }.entries.joinToString(", ") { it.key + " " + it.value.size }
        return t("You have ${items.size} notifications: $g", "உங்களுக்கு ${items.size} நோட்டிபிகேஷன்: $g")
    }

    // ---------------- automation ----------------
    private fun atTime(h: Int, m: Int): Long {
        val c = Calendar.getInstance()
        c.set(Calendar.HOUR_OF_DAY, h)
        c.set(Calendar.MINUTE, m)
        c.set(Calendar.SECOND, 0)
        if (c.timeInMillis <= System.currentTimeMillis()) c.add(Calendar.DAY_OF_YEAR, 1)
        return c.timeInMillis
    }

    private fun reminder(x: JSONObject): String {
        val cmd = x.optString("command")
        val text = x.optString("text").ifBlank { cmd }
        val daily = x.optBoolean("daily", false)
        val at = if (x.has("seconds")) System.currentTimeMillis() + x.optLong("seconds") * 1000L else atTime(x.optInt("hour"), x.optInt("minute"))
        Reminders.schedule(ctx, at, text, cmd, daily)
        if (daily) mem.addSchedule(String.format("%02d:%02d %s", x.optInt("hour"), x.optInt("minute"), text))
        return t("Reminder set", "ரிமைண்டர் செட் பண்ணிட்டேன்")
    }

    // ---------------- internet ----------------
    private fun youtube(q: String): String {
        try {
            go(Intent(Intent.ACTION_SEARCH).setPackage("com.google.android.youtube").putExtra("query", q))
        } catch (e: Exception) {
            go(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(q))))
        }
        return t("Searching YouTube", "யூடியூபில் தேடுகிறேன்")
    }

    private fun get(u: String): String {
        val c = URL(u).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 8000
        c.setRequestProperty("User-Agent", "Mozilla/5.0")
        return c.inputStream.bufferedReader().use { it.readText() }
    }

    private fun wx(c: Int): String = when (c) {
        0 -> "clear sky"
        1, 2, 3 -> "partly cloudy"
        45, 48 -> "foggy"
        in 51..57 -> "drizzle"
        in 61..67 -> "rain"
        in 71..77 -> "snow"
        in 80..82 -> "rain showers"
        in 95..99 -> "thunderstorm"
        else -> "cloudy"
    }

    private fun weather(city: String) {
        if (city.isBlank()) { say(t("Which city? Say: set my city to, and the name.", "எந்த ஊர்? set my city to என்று சொல்லி ஊர் பெயரை சொல்லுங்கள்.")); return }
        Thread {
            try {
                val g = JSONObject(get("https://geocoding-api.open-meteo.com/v1/search?count=1&name=" + Uri.encode(city))).getJSONArray("results").getJSONObject(0)
                val w = JSONObject(get("https://api.open-meteo.com/v1/forecast?latitude=" + g.getDouble("latitude") + "&longitude=" + g.getDouble("longitude") + "&current=temperature_2m,weather_code,wind_speed_10m")).getJSONObject("current")
                val temp = Math.round(w.getDouble("temperature_2m"))
                val wind = Math.round(w.getDouble("wind_speed_10m"))
                val d = wx(w.getInt("weather_code"))
                main.post { say(t("In $city it is $temp degrees, $d, wind $wind kilometres per hour", "$city ல் வெப்பநிலை $temp டிகிரி, காற்று மணிக்கு $wind கிமீ")) }
            } catch (e: Exception) {
                main.post { say(t("I could not get the weather", "வானிலை தகவல் கிடைக்கவில்லை")) }
            }
        }.start()
    }

    private fun news() {
        Thread {
            try {
                val ta = mem.s("lang", "ta-IN").startsWith("ta")
                val xml = get("https://news.google.com/rss?hl=" + (if (ta) "ta" else "en-IN") + "&gl=IN&ceid=IN:" + (if (ta) "ta" else "en"))
                val titles = Regex("<item>.*?<title>(.*?)</title>", RegexOption.DOT_MATCHES_ALL).findAll(xml).map {
                    it.groupValues[1].replace("<![CDATA[", "").replace("]]>", "")
                        .replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'")
                }.take(5).toList()
                main.post { say(if (titles.isEmpty()) t("No news found", "செய்தி கிடைக்கவில்லை") else titles.joinToString(". ")) }
            } catch (e: Exception) {
                main.post { say(t("I could not get the news", "செய்தி கிடைக்கவில்லை")) }
            }
        }.start()
    }

    /** Spoken punctuation for voice typing. */
    private fun punct(s: String): String {
        var r = s
        val map = listOf(
            "question mark" to "?", "full stop" to ".", "period" to ".", "comma" to ",", "exclamation mark" to "!",
            "new line" to "\n", "கேள்விக்குறி" to "?", "முற்றுப்புள்ளி" to ".", "கமா" to ","
        )
        for ((k, v) in map) {
            r = r.replace(Regex("\\s*" + Regex.escape(k) + "\\s*", RegexOption.IGNORE_CASE), v + (if (v == "\n") "" else " "))
        }
        return r.trim()
    }
}
