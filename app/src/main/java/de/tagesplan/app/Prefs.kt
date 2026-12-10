package de.tagesplan.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

data class TrackerState(val count: Int, val lastTime: String)
data class LogEntry(val time: String, val emoji: String, val text: String)
data class FamilyNote(val id: Long, val text: String, val done: Boolean, val createdDate: String)
data class DogProfile(val name: String, val weight: String, val info: String)
data class DayStat(val date: LocalDate, val done: Int, val total: Int)

object Prefs {
    private fun sp(ctx: Context) = ctx.getSharedPreferences("tagesplan", Context.MODE_PRIVATE)
    private fun today() = LocalDate.now().toString()
    private fun nowTime() = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm", Locale.GERMANY))

    /** Einmalige Migration von v1.1: entfernt alten 15:00-Alarm (ID 5) und speichert editierbare Liste. */
    fun ensureInitialized(ctx: Context) {
        val s = sp(ctx)
        if (s.getInt("schema_version", 1) < 2) {
            AlarmScheduler.cancelById(ctx, 5)
            AlarmScheduler.cancelSnoozeById(ctx, 5)
            if (!s.contains("reminders_json")) {
                saveReminders(ctx, Schedule.defaultItems)
            }
            s.edit().putInt("schema_version", 2).apply()
        }
        ensureTodayFresh(ctx)
    }

    private fun ensureTodayFresh(ctx: Context) {
        val s = sp(ctx)
        val todayStr = today()
        if (s.getString("daily_date", null) != todayStr) {
            s.edit()
                .putString("daily_date", todayStr)
                .remove("done_map_json")
                .remove("done_ids")
                .remove("trackers_json")
                .remove("today_log_json")
                .apply()
        }
    }

    // ---------- Termine (CRUD) ----------
    fun getReminders(ctx: Context): List<Reminder> {
        ensureInitialized(ctx)
        val raw = sp(ctx).getString("reminders_json", null) ?: return Schedule.defaultItems
        return try {
            val arr = JSONArray(raw)
            val list = mutableListOf<Reminder>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list += Reminder(
                    id = o.getInt("id"),
                    hour = o.getInt("hour"),
                    minute = o.getInt("minute"),
                    title = o.getString("title"),
                    text = o.optString("text", o.getString("title")),
                    emoji = o.optString("emoji", "🐾"),
                    color = o.optInt("color", Schedule.CARAMEL),
                    note = o.optString("note", "")
                )
            }
            list.sortedBy { it.minuteOfDay }
        } catch (_: Exception) {
            Schedule.defaultItems
        }
    }

    fun byId(ctx: Context, id: Int): Reminder? = getReminders(ctx).firstOrNull { it.id == id }

    fun saveReminders(ctx: Context, list: List<Reminder>) {
        val arr = JSONArray()
        list.sortedBy { it.minuteOfDay }.forEach { r ->
            arr.put(JSONObject().apply {
                put("id", r.id)
                put("hour", r.hour)
                put("minute", r.minute)
                put("title", r.title)
                put("text", r.text)
                put("emoji", r.emoji)
                put("color", r.color)
                put("note", r.note)
            })
        }
        sp(ctx).edit().putString("reminders_json", arr.toString()).apply()
        updateTodayHistory(ctx)
    }

    fun nextReminderId(ctx: Context): Int {
        val maxId = getReminders(ctx).maxOfOrNull { it.id } ?: 9
        return maxOf(maxId + 1, 10)
    }

    fun upsertReminder(ctx: Context, reminder: Reminder) {
        val cur = getReminders(ctx).filterNot { it.id == reminder.id }.toMutableList()
        cur.add(reminder)
        saveReminders(ctx, cur)
        if (isEnabled(ctx, reminder.id)) AlarmScheduler.schedule(ctx, reminder)
    }

    fun deleteReminder(ctx: Context, id: Int) {
        AlarmScheduler.cancelById(ctx, id)
        AlarmScheduler.cancelSnoozeById(ctx, id)
        val cur = getReminders(ctx).filterNot { it.id == id }
        saveReminders(ctx, cur)
    }

    fun resetDefaultSchedule(ctx: Context) {
        getReminders(ctx).forEach {
            AlarmScheduler.cancelById(ctx, it.id)
            AlarmScheduler.cancelSnoozeById(ctx, it.id)
        }
        AlarmScheduler.cancelById(ctx, 5)
        saveReminders(ctx, Schedule.defaultItems)
        Schedule.defaultItems.forEach { setEnabled(ctx, it.id, true) }
        AlarmScheduler.scheduleAll(ctx)
    }

    // ---------- Erinnerung an/aus ----------
    fun isEnabled(ctx: Context, id: Int): Boolean = sp(ctx).getBoolean("enabled_$id", true)

    fun setEnabled(ctx: Context, id: Int, enabled: Boolean) {
        sp(ctx).edit().putBoolean("enabled_$id", enabled).apply()
    }

    // ---------- Abgehakt inkl. Zeitstempel ----------
    fun doneTodayMap(ctx: Context): Map<Int, String> {
        ensureTodayFresh(ctx)
        val s = sp(ctx)
        val raw = s.getString("done_map_json", null)
        if (raw != null) {
            return try {
                val obj = JSONObject(raw)
                val out = mutableMapOf<Int, String>()
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    k.toIntOrNull()?.let { id -> out[id] = obj.optString(k, "") }
                }
                out
            } catch (_: Exception) {
                emptyMap()
            }
        }
        // Fallback für Migration aus v1.1 am selben Tag
        if (s.getString("done_date", null) == today()) {
            val oldIds = s.getStringSet("done_ids", emptySet()) ?: emptySet()
            return oldIds.mapNotNull { it.toIntOrNull() }.associateWith { "" }
        }
        return emptyMap()
    }

    fun doneToday(ctx: Context): Set<Int> = doneTodayMap(ctx).keys

    fun isDone(ctx: Context, id: Int): Boolean = id in doneTodayMap(ctx)

    fun doneTime(ctx: Context, id: Int): String? = doneTodayMap(ctx)[id]?.takeIf { it.isNotEmpty() }

    fun setDone(ctx: Context, id: Int, done: Boolean) {
        ensureTodayFresh(ctx)
        val cur = doneTodayMap(ctx).toMutableMap()
        val time = nowTime()
        if (done) {
            cur[id] = time
            byId(ctx, id)?.let { r -> addLog(ctx, r.emoji, "${r.title} erledigt") }
        } else {
            cur.remove(id)
        }
        val obj = JSONObject()
        cur.forEach { (k, v) -> obj.put(k.toString(), v) }
        sp(ctx).edit()
            .putString("daily_date", today())
            .putString("done_map_json", obj.toString())
            .apply()
        updateTodayHistory(ctx)
    }

    fun resetTodayDone(ctx: Context) {
        sp(ctx).edit()
            .putString("daily_date", today())
            .remove("done_map_json")
            .remove("done_ids")
            .apply()
        updateTodayHistory(ctx)
    }

    // ---------- 7-Tage-Verlauf & Serie ----------
    private fun updateTodayHistory(ctx: Context) {
        val reminders = getReminders(ctx)
        val validIds = reminders.map { it.id }.toSet()
        val doneCount = doneToday(ctx).count { it in validIds }
        val totalCount = reminders.size
        val history = loadHistoryObject(ctx)
        history.put(today(), JSONObject().apply {
            put("done", doneCount)
            put("total", totalCount)
        })
        // Ältere Einträge über 30 Tage aufräumen
        val cutoff = LocalDate.now().minusDays(30)
        val removeKeys = mutableListOf<String>()
        val keys = history.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val d = try { LocalDate.parse(k) } catch (_: Exception) { null }
            if (d == null || d.isBefore(cutoff)) removeKeys += k
        }
        removeKeys.forEach { history.remove(it) }
        sp(ctx).edit().putString("history_json", history.toString()).apply()
    }

    private fun loadHistoryObject(ctx: Context): JSONObject {
        val raw = sp(ctx).getString("history_json", null) ?: return JSONObject()
        return try { JSONObject(raw) } catch (_: Exception) { JSONObject() }
    }

    fun last7Days(ctx: Context): List<DayStat> {
        updateTodayHistory(ctx)
        val history = loadHistoryObject(ctx)
        val defaultTotal = getReminders(ctx).size
        val todayDate = LocalDate.now()
        return (6 downTo 0).map { offset ->
            val d = todayDate.minusDays(offset.toLong())
            val obj = history.optJSONObject(d.toString())
            if (obj != null) {
                DayStat(d, obj.optInt("done", 0), obj.optInt("total", defaultTotal))
            } else {
                DayStat(d, 0, defaultTotal)
            }
        }
    }

    /** Zählt aufeinanderfolgende Tage mit mindestens 75 % erledigten Terminen. */
    fun currentStreak(ctx: Context): Int {
        updateTodayHistory(ctx)
        val history = loadHistoryObject(ctx)
        var streak = 0
        var day = LocalDate.now()
        for (i in 0 until 30) {
            val obj = history.optJSONObject(day.toString())
            val done = obj?.optInt("done", 0) ?: 0
            val total = obj?.optInt("total", 0) ?: 0
            val passed = total > 0 && (done * 100 / total) >= 75
            if (passed) {
                streak++
            } else if (i > 0) {
                // Heute darf noch unfertig sein, ohne die laufende Serie abzubrechen
                break
            }
            day = day.minusDays(1)
        }
        return streak
    }

    // ---------- Schnell-Tracker (Pipi, Häufchen, Leckerli, Wasser) ----------
    private fun loadTrackersObject(ctx: Context): JSONObject {
        ensureTodayFresh(ctx)
        val raw = sp(ctx).getString("trackers_json", null) ?: return JSONObject()
        return try { JSONObject(raw) } catch (_: Exception) { JSONObject() }
    }

    fun getTracker(ctx: Context, key: String): TrackerState {
        val obj = loadTrackersObject(ctx).optJSONObject(key)
        return if (obj != null) {
            TrackerState(obj.optInt("count", 0), obj.optString("last", ""))
        } else {
            TrackerState(0, "")
        }
    }

    fun incrementTracker(ctx: Context, key: String, label: String, emoji: String) {
        val all = loadTrackersObject(ctx)
        val cur = all.optJSONObject(key) ?: JSONObject()
        val nextCount = cur.optInt("count", 0) + 1
        val t = nowTime()
        all.put(key, JSONObject().apply {
            put("count", nextCount)
            put("last", t)
        })
        sp(ctx).edit().putString("trackers_json", all.toString()).apply()
        addLog(ctx, emoji, "$label eingetragen ($nextCount. heute)")
    }

    fun decrementTracker(ctx: Context, key: String) {
        val all = loadTrackersObject(ctx)
        val cur = all.optJSONObject(key) ?: return
        val nextCount = (cur.optInt("count", 0) - 1).coerceAtLeast(0)
        all.put(key, JSONObject().apply {
            put("count", nextCount)
            put("last", if (nextCount == 0) "" else cur.optString("last", ""))
        })
        sp(ctx).edit().putString("trackers_json", all.toString()).apply()
    }

    // ---------- Tagesprotokoll ----------
    fun getTodayLog(ctx: Context): List<LogEntry> {
        ensureTodayFresh(ctx)
        val raw = sp(ctx).getString("today_log_json", null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val out = mutableListOf<LogEntry>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out += LogEntry(
                    time = o.optString("time", ""),
                    emoji = o.optString("emoji", "🐾"),
                    text = o.optString("text", "")
                )
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun addLog(ctx: Context, emoji: String, text: String) {
        ensureTodayFresh(ctx)
        val arr = try {
            JSONArray(sp(ctx).getString("today_log_json", "[]") ?: "[]")
        } catch (_: Exception) {
            JSONArray()
        }
        val next = JSONArray()
        next.put(JSONObject().apply {
            put("time", nowTime())
            put("emoji", emoji)
            put("text", text)
        })
        val maxKeep = minOf(arr.length(), 49)
        for (i in 0 until maxKeep) {
            next.put(arr.get(i))
        }
        sp(ctx).edit().putString("today_log_json", next.toString()).apply()
    }

    // ---------- Familien-Pinnwand ----------
    fun getNotes(ctx: Context): List<FamilyNote> {
        val raw = sp(ctx).getString("family_notes_json", null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val out = mutableListOf<FamilyNote>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out += FamilyNote(
                    id = o.getLong("id"),
                    text = o.getString("text"),
                    done = o.optBoolean("done", false),
                    createdDate = o.optString("date", "")
                )
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveNotes(ctx: Context, notes: List<FamilyNote>) {
        val arr = JSONArray()
        notes.forEach { n ->
            arr.put(JSONObject().apply {
                put("id", n.id)
                put("text", n.text)
                put("done", n.done)
                put("date", n.createdDate)
            })
        }
        sp(ctx).edit().putString("family_notes_json", arr.toString()).apply()
    }

    fun addNote(ctx: Context, text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        val date = LocalDate.now().format(DateTimeFormatter.ofPattern("dd.MM.", Locale.GERMANY))
        val cur = getNotes(ctx).toMutableList()
        cur.add(0, FamilyNote(System.currentTimeMillis(), clean, false, date))
        saveNotes(ctx, cur)
    }

    fun toggleNote(ctx: Context, id: Long) {
        val cur = getNotes(ctx).map { if (it.id == id) it.copy(done = !it.done) else it }
        saveNotes(ctx, cur)
    }

    fun deleteNote(ctx: Context, id: Long) {
        val cur = getNotes(ctx).filterNot { it.id == id }
        saveNotes(ctx, cur)
    }

    // ---------- Hunde-Steckbrief ----------
    fun getDogProfile(ctx: Context): DogProfile {
        val s = sp(ctx)
        return DogProfile(
            name = s.getString("dog_name", "Unser Dackel") ?: "Unser Dackel",
            weight = s.getString("dog_weight", "") ?: "",
            info = s.getString("dog_info", "") ?: ""
        )
    }

    fun saveDogProfile(ctx: Context, profile: DogProfile) {
        sp(ctx).edit()
            .putString("dog_name", profile.name.trim().ifEmpty { "Unser Dackel" })
            .putString("dog_weight", profile.weight.trim())
            .putString("dog_info", profile.info.trim())
            .apply()
    }

    // ---------- Gassi- & Spiel-Timer ----------
    fun timerRunning(ctx: Context): Boolean = sp(ctx).getBoolean("timer_running", false)
    fun timerTargetMinutes(ctx: Context): Int = sp(ctx).getInt("timer_target_min", 0)
    fun timerLabel(ctx: Context): String = sp(ctx).getString("timer_label", "Spaziergang") ?: "Spaziergang"

    fun elapsedTimerMs(ctx: Context): Long {
        val s = sp(ctx)
        val acc = s.getLong("timer_acc_ms", 0L)
        return if (s.getBoolean("timer_running", false)) {
            val started = s.getLong("timer_start_ms", System.currentTimeMillis())
            acc + (System.currentTimeMillis() - started).coerceAtLeast(0L)
        } else {
            acc
        }
    }

    fun startTimer(ctx: Context, targetMinutes: Int, label: String) {
        val s = sp(ctx)
        if (s.getBoolean("timer_running", false)) return
        s.edit()
            .putBoolean("timer_running", true)
            .putLong("timer_start_ms", System.currentTimeMillis())
            .putInt("timer_target_min", targetMinutes)
            .putString("timer_label", label)
            .apply()
    }

    fun pauseTimer(ctx: Context) {
        val elapsed = elapsedTimerMs(ctx)
        sp(ctx).edit()
            .putBoolean("timer_running", false)
            .putLong("timer_acc_ms", elapsed)
            .apply()
    }

    fun setTimerPreset(ctx: Context, targetMinutes: Int, label: String) {
        sp(ctx).edit()
            .putBoolean("timer_running", false)
            .putLong("timer_acc_ms", 0L)
            .putInt("timer_target_min", targetMinutes)
            .putString("timer_label", label)
            .apply()
    }

    fun resetTimer(ctx: Context) {
        sp(ctx).edit()
            .putBoolean("timer_running", false)
            .putLong("timer_acc_ms", 0L)
            .apply()
    }
}
