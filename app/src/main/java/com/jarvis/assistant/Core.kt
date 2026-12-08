package com.jarvis.assistant

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

enum class State { IDLE, LISTENING, THINKING, SPEAKING }

object Bus {
    @Volatile var state = State.IDLE
    @Volatile var level = 0f
    val listeners = ArrayList<(String) -> Unit>()
    fun log(s: String) { ArrayList(listeners).forEach { it(s) } }
}

class Act(val name: String, val a: JSONObject = JSONObject())

fun act(name: String, vararg kv: Pair<String, Any>): Act {
    val o = JSONObject()
    kv.forEach { o.put(it.first, it.second) }
    return Act(name, o)
}

class Memory(ctx: Context) {
    private val p = ctx.getSharedPreferences("jarvis", Context.MODE_PRIVATE)

    fun s(k: String, d: String = ""): String = p.getString(k, d) ?: d
    fun put(k: String, v: String) { p.edit().putString(k, v).apply() }
    fun flag(k: String): Boolean = p.getBoolean(k, false)
    fun setFlag(k: String, v: Boolean) { p.edit().putBoolean(k, v).apply() }

    /** Pick the Tamil or English text depending on the selected language. */
    fun tr(en: String, ta: String): String = if (s("lang", "ta-IN").startsWith("ta")) ta else en

    private fun arr(k: String): JSONArray = try { JSONArray(s(k, "[]")) } catch (e: Exception) { JSONArray() }
    private fun list(k: String): List<String> { val a = arr(k); return (0 until a.length()).map { a.getString(it) } }

    fun facts(): List<String> = list("facts")
    fun addFact(f: String) { val a = arr("facts"); a.put(f); put("facts", a.toString()) }
    fun schedule(): List<String> = list("sched")
    fun addSchedule(f: String) { val a = arr("sched"); a.put(f); put("sched", a.toString()) }

    private fun habitObj(): JSONObject = try { JSONObject(s("habits", "{}")) } catch (e: Exception) { JSONObject() }
    fun habit(app: String) { val o = habitObj(); o.put(app, o.optInt(app, 0) + 1); put("habits", o.toString()) }
    fun habits(): String {
        val o = habitObj()
        return o.keys().asSequence().sortedByDescending { o.optInt(it) }.take(3).joinToString(", ") { it + "(" + o.optInt(it) + ")" }
    }
}
