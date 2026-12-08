package com.jarvis.assistant

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin

/** Animated JARVIS / Chitti style orb. Red = idle, cyan = listening, amber = thinking, green = speaking. */
class FaceView(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private var t = 0f
    private var smooth = 0f

    override fun onDraw(c: Canvas) {
        t += 0.035f
        val cx = width / 2f
        val cy = height / 2f
        val r = min(cx, cy) * 0.92f
        val st = Bus.state
        val col = when (st) {
            State.LISTENING -> Color.rgb(0, 229, 255)
            State.THINKING -> Color.rgb(255, 193, 7)
            State.SPEAKING -> Color.rgb(0, 255, 140)
            else -> Color.rgb(255, 45, 45)
        }
        val target = if (st == State.SPEAKING) 0.45f + 0.4f * abs(sin(t * 7f)) else Bus.level
        smooth += (target - smooth) * 0.2f
        val spin = if (st == State.THINKING) 3f else 1f

        p.style = Paint.Style.STROKE
        p.strokeCap = Paint.Cap.ROUND
        for (i in 0..2) {
            p.strokeWidth = r * 0.04f
            p.color = col
            p.alpha = 230 - i * 60
            val rr = r * (0.95f - i * 0.15f)
            val a = t * (45f + i * 30f) * spin * (if (i % 2 == 0) 1f else -1f)
            val rect = RectF(cx - rr, cy - rr, cx + rr, cy + rr)
            c.drawArc(rect, a, 100f, false, p)
            c.drawArc(rect, a + 180f, 70f, false, p)
        }

        val core = r * (0.38f + 0.06f * sin(t * 2f) + 0.22f * smooth)
        p.style = Paint.Style.FILL
        p.alpha = 255
        p.shader = RadialGradient(
            cx, cy, core,
            intArrayOf(Color.WHITE, col, Color.TRANSPARENT),
            floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP
        )
        c.drawCircle(cx, cy, core, p)
        p.shader = null
        postInvalidateOnAnimation()
    }
}
