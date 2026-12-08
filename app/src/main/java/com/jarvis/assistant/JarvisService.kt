package com.jarvis.assistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.os.BatteryManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import kotlin.math.abs

/** Background assistant: continuous listening, wake word, floating orb, battery / charging alerts. */
class JarvisService : Service() {
    companion object { @Volatile var instance: JarvisService? = null }

    private lateinit var mem: Memory
    private lateinit var voice: Voice
    private lateinit var exec: Executor
    private lateinit var brain: Brain
    private val main = Handler(Looper.getMainLooper())
    private var overlay: View? = null
    private var awakeUntil = 0L
    private var lastLevel = 100

    private val batt = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_POWER_CONNECTED -> say(mem.tr("Charger connected", "சார்ஜர் இணைக்கப்பட்டது"))
                Intent.ACTION_POWER_DISCONNECTED -> say(mem.tr("Charger removed", "சார்ஜர் அகற்றப்பட்டது"))
                Intent.ACTION_BATTERY_CHANGED -> {
                    val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                    val lv = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) * 100 / (if (scale <= 0) 100 else scale)
                    val plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
                    if (lv >= 0) {
                        if (!plugged && lv <= 20 && lastLevel > 20) say(mem.tr("Battery is low, $lv percent. Please charge.", "பேட்டரி குறைவு, $lv சதவீதம். சார்ஜ் போடுங்கள்."))
                        if (!plugged && lv <= 10 && lastLevel > 10) say(mem.tr("Battery critical, $lv percent!", "பேட்டரி மிகக் குறைவு, $lv சதவீதம்!"))
                        if (plugged && lv >= 100 && lastLevel < 100) say(mem.tr("Battery is full. You can unplug.", "பேட்டரி ஃபுல். சார்ஜரை எடுக்கலாம்."))
                        lastLevel = lv
                    }
                }
            }
        }
    }

    override fun onBind(i: Intent?): IBinder? = null
    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int = START_STICKY

    override fun onCreate() {
        super.onCreate()
        mem = Memory(this)
        brain = Brain(mem)
        voice = Voice(this, mem) { onHeard(it) }
        exec = Executor(this, mem, { say(it) }, { voice.stopSpeaking() }, { voice.stop() })

        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("jarvis", "JARVIS", NotificationManager.IMPORTANCE_LOW))
        val pi = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        startForeground(
            1,
            Notification.Builder(this, "jarvis").setContentTitle("JARVIS is active")
                .setContentText("Say the wake word or tap the floating orb")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now).setContentIntent(pi).build()
        )
        val f = IntentFilter()
        f.addAction(Intent.ACTION_BATTERY_CHANGED)
        f.addAction(Intent.ACTION_POWER_CONNECTED)
        f.addAction(Intent.ACTION_POWER_DISCONNECTED)
        registerReceiver(batt, f)
        if (Settings.canDrawOverlays(this)) showOverlay()
        instance = this
        voice.start()
        val n = mem.s("name")
        say(mem.tr("Hello " + (if (n.isBlank()) "boss" else n) + ", JARVIS is online.", "வணக்கம் " + (if (n.isBlank()) "பாஸ்" else n) + ", நான் தயார்."))
    }

    override fun onDestroy() {
        instance = null
        try { unregisterReceiver(batt) } catch (e: Exception) {}
        overlay?.let { try { (getSystemService(WINDOW_SERVICE) as WindowManager).removeView(it) } catch (e: Exception) {} }
        voice.shutdown()
        super.onDestroy()
    }

    fun say(t: String) {
        main.post {
            Bus.log("🤖 $t")
            voice.speak(t)
        }
    }

    /** Called when the orb is tapped. */
    fun wake() {
        awakeUntil = System.currentTimeMillis() + 20000
        voice.start()
        say(mem.tr("Yes?", "சொல்லுங்க"))
    }

    private fun wakeWords(): List<String> {
        val custom = mem.s("wake", "jarvis").split(",").map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        return (custom + listOf("jarvis", "chitti", "chiti", "ஜார்விஸ்", "ஜார்வீஸ்", "சிட்டி")).distinct()
    }

    private fun onHeard(raw: String) {
        val t = raw.trim()
        if (t.isEmpty()) return
        Bus.log("🎤 $t")
        if (exec.dictation) { handle(t); return }
        val low = t.lowercase()
        val now = System.currentTimeMillis()
        val hit = wakeWords().firstOrNull { low.contains(it) }
        if (hit != null) {
            awakeUntil = now + 20000
            val cmd = t.substring(low.indexOf(hit) + hit.length).trim(' ', ',', '.', '!')
            if (cmd.isEmpty()) say(mem.tr("Yes boss?", "சொல்லுங்க பாஸ்")) else handle(cmd)
        } else if (now < awakeUntil) {
            awakeUntil = now + 20000
            handle(t)
        }
    }

    /** Main entry point for every command (voice, typed, reminders). */
    fun handle(text: String) {
        Bus.log("🗣 $text")
        if (exec.dictation) {
            val r = Rules.parse(text)
            if (r != null && r.size == 1 && r[0].name == "dictation") exec.perform(r[0])
            else exec.perform(act("type", "text" to text))
            return
        }
        val offline = Rules.parse(text)
        if (offline != null) { exec.runAll(offline); return }
        if (mem.s("key").isBlank()) {
            say(mem.tr("I did not understand. Add an API key in the app for smart conversation.", "புரியலை. ஸ்மார்ட் உரையாடலுக்கு ஆப்பில் API key சேர்க்கவும்."))
            return
        }
        Bus.state = State.THINKING
        Thread {
            val res = brain.ask(text)
            main.post {
                if (res.first.isNotBlank()) say(res.first)
                exec.runAll(res.second)
            }
        }.start()
    }

    private fun showOverlay() {
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val v = FaceView(this)
        val size = (110 * resources.displayMetrics.density).toInt()
        val lp = WindowManager.LayoutParams(
            size, size, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        lp.x = 20
        lp.y = 300
        var dx = 0f
        var dy = 0f
        var sx = 0
        var sy = 0
        var moved = false
        v.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { dx = e.rawX; dy = e.rawY; sx = lp.x; sy = lp.y; moved = false }
                MotionEvent.ACTION_MOVE -> {
                    val mx = (e.rawX - dx).toInt()
                    val my = (e.rawY - dy).toInt()
                    if (abs(mx) > 10 || abs(my) > 10) moved = true
                    lp.x = sx + mx
                    lp.y = sy + my
                    wm.updateViewLayout(v, lp)
                }
                MotionEvent.ACTION_UP -> { if (!moved) wake() }
            }
            true
        }
        wm.addView(v, lp)
        overlay = v
    }
}
