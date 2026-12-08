package com.jarvis.assistant

/** Offline command parser: English + Tamil + Tanglish keywords. Returns null when it cannot understand (then the online brain is used). */
object Rules {
    private val sep = Regex("\\s+(?:and then|then|after that|apram|appuram|அப்புறம்|அப்பறம்|பிறகு)\\s+")

    fun parse(raw: String): List<Act>? {
        val out = ArrayList<Act>()
        for (p in raw.trim().split(sep)) {
            if (p.isBlank()) continue
            out.add(one(p.trim()) ?: return null)
        }
        return if (out.isEmpty()) null else out
    }

    fun clock(t: String): Pair<Int, Int>? {
        val m = Regex("(\\d{1,2})(?:[:.](\\d{2}))?\\s*(am|pm|a\\.m\\.?|p\\.m\\.?)?").find(t) ?: return null
        var h = m.groupValues[1].toInt()
        val mi = m.groupValues[2].ifEmpty { "0" }.toInt()
        val ap = m.groupValues[3].lowercase()
        if ((ap.startsWith("p") || t.contains("மாலை") || t.contains("இரவு")) && h < 12) h += 12
        if (ap.startsWith("a") && h == 12) h = 0
        return if (h in 0..23 && mi in 0..59) Pair(h, mi) else null
    }

    private fun one(r0: String): Act? {
        val r = r0.trim().trimEnd('.', '?', '!')
        val t = r.lowercase()
        fun h(vararg w: String) = w.any { t.contains(it) }
        fun m(re: String) = Regex(re, RegexOption.IGNORE_CASE).find(r)
        val off = h("disable", "ஆஃப்", "அணை", "நிறுத்து") || Regex("\\boff\\b").containsMatchIn(t)
        val short = t.split(" ").size <= 6

        // ---- voice control ----
        m("^(?:change|set)\\s+(?:the\\s+)?wake\\s*word\\s+(?:to\\s+)?(.+)$")?.let { return act("set_wake_word", "word" to it.groupValues[1]) }
        if (h("speak english", "english mode", "இங்கிலீஷ் பேசு", "ஆங்கிலத்தில் பேசு")) return act("set_language", "lang" to "en-IN")
        if (h("speak tamil", "tamil mode", "தமிழில் பேசு")) return act("set_language", "lang" to "ta-IN")
        if (h("stop listening", "go to sleep", "sleep mode", "தூங்கு")) return act("sleep")
        if (h("stop typing", "typing off", "typing mode off", "டைப்பிங் நிறுத்து")) return act("dictation", "on" to false)
        if (h("start typing", "typing mode", "typing on", "டைப்பிங் மோடு")) return act("dictation", "on" to true)
        if (t == "stop" || t == "நிறுத்து" || h("stop scroll")) return act("stop")

        // ---- screen control ----
        if (h("screenshot", "ஸ்கிரீன்ஷாட்", "ஸ்க்ரீன்ஷாட்")) return act("screenshot")
        if (h("screen record", "ஸ்கிரீன் ரெக்கார்ட்")) return act("screen_record")
        if (h("read screen", "read the screen", "screen read", "ஸ்கிரீன் படி", "திரையை படி")) return act("read_screen")
        if (h("auto scroll", "autoscroll", "ஆட்டோ ஸ்க்ரோல்")) return act("auto_scroll", "on" to !off)
        if (h("scroll", "ஸ்க்ரோல்")) return act("scroll", "dir" to (if (h("up", "மேலே")) "up" else "down"))
        if (h("swipe left", "ஸ்வைப் லெஃப்ட்")) return act("swipe", "dir" to "left")
        if (h("swipe right", "ஸ்வைப் ரைட்")) return act("swipe", "dir" to "right")
        if (h("zoom in", "ஜூம் இன்")) return act("zoom", "in" to true)
        if (h("zoom out", "ஜூம் அவுட்")) return act("zoom", "in" to false)
        if (h("double tap", "டபுள் டேப்")) return act("double_tap")
        if (h("long press", "லாங் பிரெஸ்")) return act("long_press")
        m("^(?:tap|click|press)\\b(?:\\s+on)?\\s*(.*)$")?.let {
            val w = it.groupValues[1].trim()
            return act("tap", "text" to (if (w == "anywhere" || w == "here") "" else w))
        }
        if (t in setOf("back", "go back", "பேக்", "பின்னால் போ")) return act("back")
        if (t in setOf("home", "go home", "ஹோம்", "ஹோம் போ")) return act("home")
        if (h("recent apps", "recents", "ரீசென்ட்")) return act("recents")

        // ---- voice typing ----
        m("^replace\\s+(.+?)\\s+with\\s+(.+)$")?.let { return act("replace", "from" to it.groupValues[1], "to" to it.groupValues[2]) }
        if (h("delete last word", "remove last word")) return act("delete", "what" to "word")
        if (h("delete all", "clear text", "delete everything")) return act("delete", "what" to "all")
        if (t in setOf("select all", "copy", "paste", "cut")) return act("edit", "op" to t.replace(" ", "_"))
        m("^(?:type|write)\\s+(.+)$")?.let { return act("type", "text" to it.groupValues[1]) }

        // ---- calls ----
        if (h("end call", "cut call", "hang up", "call cut", "கால் கட்", "கால் முடி")) return act("end_call")
        if (h("answer call", "pick up call", "attend call", "கால் எடு")) return act("answer_call")
        if (h("reject call", "decline call", "கால் ரிஜெக்ட்")) return act("reject_call")
        if (h("call history", "recent calls", "missed call", "கால் ஹிஸ்டரி")) return act("call_history")
        if (h("speaker") && short) return act("speaker", "on" to !off)
        m("^(?:call|dial)\\s+(.+)$")?.let { return act("call", "who" to it.groupValues[1]) }
        Regex("^(.+?)\\s*(?:க்கு|கு|ku)\\s+(?:கால்|call)(?:\\s+\\S+)?$").find(t)?.let { return act("call", "who" to it.groupValues[1]) }

        // ---- WhatsApp ----
        m("^(?:send\\s+)?(?:a\\s+)?whatsapp(?:\\s+message)?\\s+to\\s+(\\S+)\\s+(?:saying\\s+|that\\s+)?(.+)$")?.let {
            return act("whatsapp_send", "who" to it.groupValues[1], "text" to it.groupValues[2])
        }
        m("^(?:open\\s+)?whatsapp\\s+chat\\s+(?:of\\s+|with\\s+)?(.+)$")?.let { return act("whatsapp_chat", "who" to it.groupValues[1]) }
        m("^search\\s+(?:whatsapp|chats?)\\s+(?:for\\s+)?(.+)$")?.let { return act("whatsapp_search", "query" to it.groupValues[1]) }

        // ---- notifications ----
        if (h("clear notification", "notifications clear", "நோட்டிபிகேஷன் கிளியர்")) return act("clear_notifications")
        if (h("notification summary", "summary of notification")) return act("notification_summary")
        if (h("important alert")) return act("important_alerts", "on" to !off)
        if (h("notification", "நோட்டிபிகேஷன்", "நோட்டிஃபிகேஷன்")) {
            val app = when {
                h("whatsapp", "வாட்ஸ்அப்") -> "whatsapp"
                h("instagram", "இன்ஸ்டா") -> "instagram"
                h("sms", "message", "மெசேஜ்") -> "sms"
                else -> ""
            }
            return act("read_notifications", "app" to app)
        }

        // ---- phone settings ----
        if (short && h("wifi", "wi-fi", "வைஃபை", "வைபை")) return act("wifi", "on" to !off)
        if (short && h("bluetooth", "ப்ளூடூத்", "புளூடூத்")) return act("bluetooth", "on" to !off)
        if (short && h("flashlight", "flash light", "torch", "டார்ச்", "ஃபிளாஷ்", "பிளாஷ்")) return act("flashlight", "on" to !off)
        if (short && h("airplane", "flight mode", "விமான")) return act("airplane", "on" to !off)
        if (short && h("mobile data", "டேட்டா")) return act("mobile_data", "on" to !off)
        if (short && h("location", "லொகேஷன்")) return act("location", "on" to !off)
        if (short && h("volume", "வால்யூம்", "சத்தம்")) {
            val n = Regex("(\\d{1,3})").find(t)?.value?.toIntOrNull()
            if (n != null) return act("volume", "level" to n)
            val d = when {
                h("max", "full", "மேக்ஸ்") -> "max"
                h("mute", "silent", "ம்யூட்") -> "mute"
                h("down", "decrease", "reduce", "low", "குறை") -> "down"
                else -> "up"
            }
            return act("volume", "dir" to d)
        }
        if (short && h("brightness", "பிரைட்னஸ்")) {
            val n = Regex("(\\d{1,3})").find(t)?.value?.toIntOrNull()
            if (n != null) return act("brightness", "level" to n)
            val d = when {
                h("max", "full") -> "max"
                h("down", "decrease", "reduce", "low", "குறை") -> "down"
                else -> "up"
            }
            return act("brightness", "dir" to d)
        }
        if (short && h("battery", "பேட்டரி")) return act("battery")
        if (Regex("^(?:what(?:'s| is)?(?: the)? time(?: is it| now)?|time now|current time)$").containsMatchIn(t) || h("நேரம் என்ன", "மணி என்ன")) return act("time")
        if (Regex("^(?:what(?:'s| is)?(?: the)? (?:date|day)(?: today)?|today'?s date)$").containsMatchIn(t) || h("தேதி என்ன")) return act("date")

        // ---- apps ----
        if (h("close app", "exit app", "close this app", "ஆப் மூடு")) return act("close_app")
        if (h("switch app", "next app", "ஆப் மாத்து")) return act("switch_app")
        m("^(?:app\\s+)?(?:settings|permissions)\\s+(?:of|for)\\s+(.+)$")?.let { return act("app_settings", "name" to it.groupValues[1]) }
        m("^(?:open|launch|start)\\s+(.+)$")?.let { return act("open_app", "name" to it.groupValues[1]) }
        Regex("^(.+?)\\s*(?:ஓபன்|open)\\s*(?:பண்ணு|பன்னு|செய்|pannu)?$").find(t)?.let { return act("open_app", "name" to it.groupValues[1]) }

        // ---- internet ----
        m("^(?:youtube|play|play on youtube|search youtube for|youtube search)\\s+(.+)$")?.let { return act("youtube", "q" to it.groupValues[1]) }
        m("^(?:google|search google for|search for|search|google search)\\s+(.+)$")?.let { return act("google", "q" to it.groupValues[1]) }
        if (h("weather", "வானிலை")) {
            val city = m("(?:in|at|for)\\s+([a-z ]+)$")?.groupValues?.get(1)?.trim() ?: ""
            return act("weather", "city" to city)
        }
        if (short && h("news", "செய்தி")) return act("news")

        // ---- automation ----
        if (h("alarm", "அலாரம்")) {
            val c = clock(t)
            if (c != null) return act("alarm", "hour" to c.first, "minute" to c.second)
        }
        if (h("timer", "டைமர்")) {
            Regex("(\\d+)\\s*(second|sec|minute|min|hour|hr)").find(t)?.let {
                val n = it.groupValues[1].toLong()
                val u = it.groupValues[2]
                val sec = n * (if (u.startsWith("h")) 3600L else if (u.startsWith("m")) 60L else 1L)
                return act("timer", "seconds" to sec)
            }
        }
        m("^remind me\\s+in\\s+(\\d+)\\s*(second|sec|minute|min|hour|hr)\\w*\\s+(?:to\\s+)?(.+)$")?.let {
            val n = it.groupValues[1].toLong()
            val u = it.groupValues[2].lowercase()
            val sec = n * (if (u.startsWith("h")) 3600L else if (u.startsWith("m")) 60L else 1L)
            return act("reminder", "seconds" to sec, "text" to it.groupValues[3])
        }
        m("^(daily\\s+)?remind me\\s+at\\s+(\\d{1,2}(?:[:.]\\d{2})?\\s*(?:am|pm)?)\\s+(?:to\\s+)?(.+)$")?.let {
            val c = clock(it.groupValues[2].lowercase())
            if (c != null) return act("reminder", "hour" to c.first, "minute" to c.second, "text" to it.groupValues[3], "daily" to it.groupValues[1].isNotBlank())
        }
        m("^at\\s+(\\d{1,2}(?:[:.]\\d{2})?\\s*(?:am|pm)?)\\s+(.+)$")?.let {
            val c = clock(it.groupValues[1].lowercase())
            if (c != null) return act("reminder", "hour" to c.first, "minute" to c.second, "text" to "", "command" to it.groupValues[2])
        }
        if (h("my schedule", "daily schedule", "என் ஷெட்யூல்")) return act("schedule_read")

        // ---- personal memory ----
        m("^(?:my name is|call me)\\s+(.+)$")?.let { return act("set_name", "name" to it.groupValues[1]) }
        if (h("what is my name", "what's my name", "என் பெயர் என்ன")) return act("recall_name")
        m("^(?:set\\s+)?(?:my\\s+)?city\\s+(?:to|is)\\s+(.+)$")?.let { return act("set_city", "city" to it.groupValues[1]) }
        m("^remember\\s+(?:that\\s+)?(.+)$")?.let { return act("remember", "text" to it.groupValues[1]) }
        if (h("what do you remember", "what do you know about me")) return act("recall")
        return null
    }
}
