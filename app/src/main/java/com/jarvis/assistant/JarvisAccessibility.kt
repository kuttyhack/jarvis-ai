package com.jarvis.assistant

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/** The "hands" of JARVIS: screen reading, taps, swipes, scrolling, typing and flipping settings switches. */
class JarvisAccessibility : AccessibilityService() {
    companion object { @Volatile var instance: JarvisAccessibility? = null }

    private val main = Handler(Looper.getMainLooper())
    private val w get() = resources.displayMetrics.widthPixels.toFloat()
    private val h get() = resources.displayMetrics.heightPixels.toFloat()

    override fun onServiceConnected() { instance = this }
    override fun onUnbind(intent: android.content.Intent?): Boolean { instance = null; return super.onUnbind(intent) }
    override fun onAccessibilityEvent(e: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    // ---------- global buttons ----------
    fun back() { performGlobalAction(GLOBAL_ACTION_BACK) }
    fun home() { performGlobalAction(GLOBAL_ACTION_HOME) }
    fun recents() { performGlobalAction(GLOBAL_ACTION_RECENTS) }
    fun screenshot() { performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT) }

    fun switchApp() { recents(); main.postDelayed({ recents() }, 350) }

    fun closeApp() {
        recents()
        main.postDelayed({
            gesture(listOf(stroke(w / 2, h * 0.55f, w / 2, h * 0.08f, 180)))
            main.postDelayed({ home() }, 900)
        }, 1000)
    }

    /** Opens quick settings and presses the built-in screen recorder tile. */
    fun recordScreen() {
        performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
        main.postDelayed({
            clickAny(listOf("Screen record", "Screen recorder", "ஸ்கிரீன் ரெக்கார்ட்"))
            main.postDelayed({ clickAny(listOf("Start now", "Start", "தொடங்கு")) }, 1500)
        }, 1200)
    }

    // ---------- gestures ----------
    private fun stroke(x1: Float, y1: Float, x2: Float, y2: Float, dur: Long, start: Long = 0L): GestureDescription.StrokeDescription {
        val p = Path()
        p.moveTo(x1, y1)
        if (x1 != x2 || y1 != y2) p.lineTo(x2, y2)
        return GestureDescription.StrokeDescription(p, start, dur)
    }

    private fun gesture(strokes: List<GestureDescription.StrokeDescription>) {
        val b = GestureDescription.Builder()
        strokes.forEach { b.addStroke(it) }
        dispatchGesture(b.build(), null, null)
    }

    fun scroll(dir: String) {
        if (dir == "up") gesture(listOf(stroke(w / 2, h * 0.3f, w / 2, h * 0.7f, 350)))
        else gesture(listOf(stroke(w / 2, h * 0.7f, w / 2, h * 0.3f, 350)))
    }

    fun swipe(dir: String) {
        if (dir == "right") gesture(listOf(stroke(w * 0.2f, h / 2, w * 0.8f, h / 2, 300)))
        else gesture(listOf(stroke(w * 0.8f, h / 2, w * 0.2f, h / 2, 300)))
    }

    fun tap() { gesture(listOf(stroke(w / 2, h / 2, w / 2, h / 2, 60))) }
    fun longPress() { gesture(listOf(stroke(w / 2, h / 2, w / 2, h / 2, 900))) }
    fun doubleTap() { tap(); main.postDelayed({ tap() }, 130) }

    fun zoom(inn: Boolean) {
        val cx = w / 2
        val cy = h / 2
        val near = 60f
        val far = 320f
        val a = if (inn) near else far
        val b = if (inn) far else near
        gesture(listOf(
            stroke(cx - a, cy - a, cx - b, cy - b, 400),
            stroke(cx + a, cy + a, cx + b, cy + b, 400)
        ))
    }

    // ---------- reading / clicking ----------
    fun texts(): String {
        val sb = StringBuilder()
        fun walk(n: AccessibilityNodeInfo?) {
            if (n == null) return
            if (n.isVisibleToUser) {
                val s = n.text ?: n.contentDescription
                if (!s.isNullOrBlank()) sb.append(s).append(". ")
            }
            for (i in 0 until n.childCount) walk(n.getChild(i))
        }
        walk(rootInActiveWindow)
        return sb.toString()
    }

    private fun clickNode(n: AccessibilityNodeInfo?): Boolean {
        var c = n
        var d = 0
        while (c != null && d < 6) {
            if (c.isClickable) return c.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            c = c.parent
            d++
        }
        return false
    }

    /** Click the first node whose text or description matches any of the words. */
    fun clickAny(words: List<String>): Boolean {
        val r = rootInActiveWindow ?: return false
        for (word in words) {
            for (n in r.findAccessibilityNodeInfosByText(word)) if (clickNode(n)) return true
        }
        return false
    }

    private fun findSwitch(n: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val cn = n.className?.toString() ?: ""
        if (n.isCheckable && (cn.contains("Switch") || cn.contains("Toggle") || cn.contains("CheckBox"))) return n
        for (i in 0 until n.childCount) {
            val c = n.getChild(i) ?: continue
            val f = findSwitch(c)
            if (f != null) return f
        }
        return null
    }

    /** Finds a switch (near [label] if given, else the first one) and clicks it if it is not already in the wanted state. */
    fun flipSwitch(on: Boolean, label: String?): Boolean {
        val r = rootInActiveWindow ?: return false
        var target: AccessibilityNodeInfo? = null
        if (label != null) {
            for (n in r.findAccessibilityNodeInfosByText(label)) {
                var p: AccessibilityNodeInfo? = n
                var d = 0
                while (p != null && d < 4 && target == null) { target = findSwitch(p); p = p.parent; d++ }
                if (target != null) break
            }
        }
        if (target == null) target = findSwitch(r)
        val t = target ?: return false
        if (t.isChecked == on) return true
        return clickNode(t)
    }

    // ---------- typing ----------
    private fun editable(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (n == null) return null
        if (n.isEditable) return n
        for (i in 0 until n.childCount) { val f = editable(n.getChild(i)); if (f != null) return f }
        return null
    }

    private fun field(): AccessibilityNodeInfo? =
        rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: editable(rootInActiveWindow)

    private fun current(n: AccessibilityNodeInfo): String = if (n.isShowingHintText) "" else (n.text?.toString() ?: "")

    private fun setText(n: AccessibilityNodeInfo, s: String): Boolean {
        val b = Bundle()
        b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, s)
        val ok = n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b)
        val sel = Bundle()
        sel.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, s.length)
        sel.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, s.length)
        n.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, sel)
        return ok
    }

    fun type(text: String): Boolean {
        val n = field() ?: return false
        val cur = current(n)
        val glue = if (cur.isEmpty() || cur.endsWith(" ") || cur.endsWith("\n") || (text.isNotEmpty() && text[0] in ",.?!;:")) "" else " "
        return setText(n, cur + glue + text)
    }

    fun delete(what: String) {
        val n = field() ?: return
        val cur = current(n)
        setText(n, if (what == "all") "" else cur.trimEnd().substringBeforeLast(' ', ""))
    }

    fun replace(from: String, to: String) {
        val n = field() ?: return
        setText(n, current(n).replace(from, to, ignoreCase = true))
    }

    fun edit(op: String) {
        val n = field() ?: return
        when (op) {
            "select_all" -> {
                val b = Bundle()
                b.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0)
                b.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, current(n).length)
                n.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, b)
            }
            "copy" -> n.performAction(AccessibilityNodeInfo.ACTION_COPY)
            "paste" -> n.performAction(AccessibilityNodeInfo.ACTION_PASTE)
            "cut" -> n.performAction(AccessibilityNodeInfo.ACTION_CUT)
        }
    }
}
