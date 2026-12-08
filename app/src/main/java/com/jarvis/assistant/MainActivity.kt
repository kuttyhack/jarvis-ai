package com.jarvis.assistant

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private lateinit var log: TextView
    private lateinit var mem: Memory
    private val listener: (String) -> Unit = { s ->
        runOnUiThread { log.text = (log.text.toString() + s + "\n").takeLast(3000) }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun btn(label: String, f: () -> Unit): Button {
        val b = Button(this)
        b.text = label
        b.isAllCaps = false
        b.setOnClickListener { f() }
        return b
    }

    private fun inputBox(hint: String, value: String, pwd: Boolean = false): EditText {
        val e = EditText(this)
        e.hint = hint
        e.setText(value)
        e.setTextColor(Color.WHITE)
        e.setHintTextColor(Color.GRAY)
        if (pwd) e.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        return e
    }

    private fun label(s: String): TextView {
        val t = TextView(this)
        t.text = s
        t.setTextColor(Color.rgb(0, 229, 255))
        t.textSize = 15f
        t.setPadding(0, dp(14), 0, dp(4))
        return t
    }

    private fun openSettings(action: String, pkgUri: Boolean = false) {
        val i = Intent(action)
        if (pkgUri) i.data = Uri.parse("package:$packageName")
        startActivity(i)
    }

    private fun askPermissions() {
        val p = mutableListOf(
            Manifest.permission.RECORD_AUDIO, Manifest.permission.CALL_PHONE, Manifest.permission.READ_CONTACTS,
            Manifest.permission.READ_CALL_LOG, Manifest.permission.ANSWER_PHONE_CALLS, Manifest.permission.READ_PHONE_STATE
        )
        if (Build.VERSION.SDK_INT >= 33) p.add(Manifest.permission.POST_NOTIFICATIONS)
        requestPermissions(p.toTypedArray(), 1)
    }

    private fun startJarvis() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            askPermissions()
            Toast.makeText(this, "Allow permissions, then press START again", Toast.LENGTH_LONG).show()
            return
        }
        startForegroundService(Intent(this, JarvisService::class.java))
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        mem = Memory(this)
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.BLACK)
        root.setPadding(dp(14), dp(14), dp(14), dp(24))
        val wrap = LinearLayout.LayoutParams(-1, -2)

        root.addView(FaceView(this), LinearLayout.LayoutParams(-1, dp(240)))

        log = TextView(this)
        log.setTextColor(Color.rgb(0, 229, 255))
        log.textSize = 13f
        log.text = "JARVIS ready. Do the setup steps below, then press START.\n"
        val sv = ScrollView(this)
        sv.addView(log)
        root.addView(sv, LinearLayout.LayoutParams(-1, dp(150)))

        val cmd = inputBox("Type a command (or just talk)", "")
        root.addView(cmd, wrap)
        root.addView(btn("Send command") {
            val s = cmd.text.toString().trim()
            val svc = JarvisService.instance
            if (svc == null) Toast.makeText(this, "Press START first", Toast.LENGTH_SHORT).show()
            else if (s.isNotEmpty()) { svc.handle(s); cmd.setText("") }
        }, wrap)

        val row = LinearLayout(this)
        row.addView(btn("▶ START") { startJarvis() }, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(btn("🎙 Wake") { JarvisService.instance?.wake() }, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(btn("■ STOP") { stopService(Intent(this, JarvisService::class.java)) }, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(row, wrap)

        root.addView(label("Language"), wrap)
        val lrow = LinearLayout(this)
        lrow.addView(btn("தமிழ்") { mem.put("lang", "ta-IN") }, LinearLayout.LayoutParams(0, -2, 1f))
        lrow.addView(btn("English") { mem.put("lang", "en-IN") }, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(lrow, wrap)

        root.addView(label("Settings"), wrap)
        val key = inputBox("Anthropic API key (for smart AI brain)", mem.s("key"), true)
        val model = inputBox("Model", mem.s("model", "claude-haiku-5-5"))
        val wake = inputBox("Wake words, comma separated (e.g. jarvis, ஜார்விஸ்)", mem.s("wake", "jarvis"))
        val name = inputBox("Your name", mem.s("name"))
        root.addView(key, wrap)
        root.addView(model, wrap)
        root.addView(wake, wrap)
        root.addView(name, wrap)
        root.addView(btn("Save settings") {
            mem.put("key", key.text.toString().trim())
            mem.put("model", model.text.toString().trim().ifEmpty { "claude-haiku-5-5" })
            mem.put("wake", wake.text.toString().trim().lowercase().ifEmpty { "jarvis" })
            mem.put("name", name.text.toString().trim())
            Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show()
        }, wrap)

        root.addView(label("Setup (do once)"), wrap)
        root.addView(btn("1. Microphone, calls, contacts permissions") { askPermissions() }, wrap)
        root.addView(btn("2. Display over other apps (floating orb)") { openSettings(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, true) }, wrap)
        root.addView(btn("3. Accessibility (screen control, typing)") { openSettings(Settings.ACTION_ACCESSIBILITY_SETTINGS) }, wrap)
        root.addView(btn("4. Notification access") { openSettings(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) }, wrap)
        root.addView(btn("5. Modify system settings (brightness)") { openSettings(Settings.ACTION_MANAGE_WRITE_SETTINGS, true) }, wrap)
        root.addView(btn("If 3 or 4 are greyed out: App info page") { openSettings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, true) }, wrap)
        val hint = TextView(this)
        hint.setTextColor(Color.GRAY)
        hint.textSize = 12f
        hint.text = "Android 13+: on the App info page tap the ⋮ menu and choose \"Allow restricted settings\", then enable Accessibility and Notification access."
        root.addView(hint, wrap)

        val all = ScrollView(this)
        all.setBackgroundColor(Color.BLACK)
        all.addView(root)
        setContentView(all)
    }

    override fun onResume() { super.onResume(); if (!Bus.listeners.contains(listener)) Bus.listeners.add(listener) }
    override fun onPause() { Bus.listeners.remove(listener); super.onPause() }
}
