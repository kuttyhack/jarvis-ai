package com.jarvis.assistant

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Online AI brain (Claude API). Turns natural speech into {reply, actions[]} that the Executor runs. */
class Brain(private val mem: Memory) {
    private val hist = ArrayList<Pair<String, String>>()

    private fun system(): String {
        val now = SimpleDateFormat("EEEE d MMMM yyyy, h:mm a", Locale.ENGLISH).format(Date())
        val name = mem.s("name")
        val facts = mem.facts().takeLast(20).joinToString("; ")
        val habits = mem.habits()
        return "You are JARVIS, a friendly, witty personal AI assistant living inside the user's Android phone (like Chitti the robot from Enthiran). " +
            "Your answers are spoken aloud, so keep them short (1-2 sentences), natural, no markdown, no emojis. " +
            "Reply in the language the user spoke: Tamil (Tamil script) or English. " +
            "Reply ONLY with one JSON object: {\"reply\":\"spoken reply\",\"actions\":[{\"name\":\"...\",\"args\":{...}}]}. " +
            "Use actions only when the user wants the phone to DO something, otherwise use an empty list. You may chain several actions in order. " +
            "Never invent weather, news or live data: use the weather / news actions. " +
            "Actions: call{who}, end_call, answer_call, reject_call, call_history, speaker{on}; " +
            "open_app{name}, close_app, switch_app, app_settings{name}; " +
            "wifi{on}, bluetooth{on}, mobile_data{on}, airplane{on}, location{on}, flashlight{on}, volume{dir:up|down|max|mute or level:0-100}, brightness{dir:up|down|max or level:0-100}, battery; " +
            "back, home, recents, screenshot, screen_record, read_screen, scroll{dir:up|down}, auto_scroll{on}, swipe{dir:left|right}, tap{text}, long_press, double_tap, zoom{in:true|false}, stop; " +
            "type{text}, dictation{on}, delete{what:word|all}, replace{from,to}, edit{op:select_all|copy|paste|cut}; " +
            "whatsapp_send{who,text}, whatsapp_chat{who}, whatsapp_search{query}; " +
            "read_notifications{app:whatsapp|instagram|sms|empty}, notification_summary, clear_notifications, important_alerts{on}; " +
            "alarm{hour,minute}, timer{seconds}, reminder{seconds or hour+minute, text, command, daily}, schedule_read; " +
            "google{q}, youtube{q}, weather{city}, news, time, date; " +
            "remember{text}, set_name{name}, set_city{city}, set_wake_word{word}, set_language{lang:ta-IN|en-IN}, sleep. " +
            "Hours use 24h format. " +
            "Context: now=" + now + "; user name=" + (if (name.isBlank()) "unknown" else name) +
            "; known facts=" + (if (facts.isBlank()) "none" else facts) +
            "; most used apps=" + (if (habits.isBlank()) "unknown" else habits) + ". " +
            "Use these facts for personal recommendations and context."
    }

    /** Blocking. Call on a background thread. */
    fun ask(text: String): Pair<String, List<Act>> {
        return try {
            val msgs = JSONArray()
            hist.takeLast(8).forEach { msgs.put(JSONObject().put("role", it.first).put("content", it.second)) }
            msgs.put(JSONObject().put("role", "user").put("content", text))
            val body = JSONObject()
                .put("model", mem.s("model", "claude-haiku-5-5"))
                .put("max_tokens", 700)
                .put("system", system())
                .put("messages", msgs)
            val c = URL("https://api.anthropic.com/v1/messages").openConnection() as HttpURLConnection
            c.requestMethod = "POST"
            c.connectTimeout = 10000
            c.readTimeout = 30000
            c.doOutput = true
            c.setRequestProperty("content-type", "application/json")
            c.setRequestProperty("x-api-key", mem.s("key"))
            c.setRequestProperty("anthropic-version", "2023-06-01")
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = c.responseCode
            val resp = (if (code in 200..299) c.inputStream else c.errorStream).bufferedReader().use { it.readText() }
            if (code !in 200..299) {
                val msg = try { JSONObject(resp).getJSONObject("error").getString("message") } catch (e: Exception) { resp.take(120) }
                Bus.log("⚠ API $code: $msg")
                val say = if (code == 401) mem.tr("The API key looks wrong.", "API key தவறாக இருக்கு.") else mem.tr("The AI service returned an error.", "AI சேவையில் பிழை.")
                return Pair(say, emptyList())
            }
            val txt = JSONObject(resp).getJSONArray("content").getJSONObject(0).getString("text")
            val s = txt.indexOf('{')
            val e = txt.lastIndexOf('}')
            val j = if (s >= 0 && e > s) JSONObject(txt.substring(s, e + 1)) else JSONObject().put("reply", txt)
            hist.add(Pair("user", text))
            hist.add(Pair("assistant", txt))
            while (hist.size > 16) hist.removeAt(0)
            val arr = j.optJSONArray("actions") ?: JSONArray()
            val acts = (0 until arr.length()).map {
                val o = arr.getJSONObject(it)
                Act(o.optString("name"), o.optJSONObject("args") ?: JSONObject())
            }
            Pair(j.optString("reply"), acts)
        } catch (e: Exception) {
            Bus.log("⚠ Brain: " + e.message)
            Pair(mem.tr("I could not reach the internet.", "இன்டர்நெட் கிடைக்கவில்லை."), emptyList())
        }
    }
}
